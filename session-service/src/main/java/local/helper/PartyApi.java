package local.helper;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

import static local.helper.Game.*;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/v1/campaigns/{campaign}/party")
class PartyApi {
    private final JdbcTemplate db;
    private final ObjectMapper json;

    PartyApi(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    @GetMapping
    JsonNode read(@PathVariable UUID campaign) throws Exception {
        var rows = db.queryForList("""
            SELECT jsonb_build_object('version',party_version,'heroes',heroes,'battle',battle)::text
            FROM campaign WHERE id=?
            """, String.class, campaign);
        if (rows.isEmpty()) throw new ResponseStatusException(NOT_FOUND,"Кампания не найдена");
        return json.readTree(rows.getFirst());
    }

    @PutMapping
    @Transactional
    Map<String,Long> save(@PathVariable UUID campaign, @RequestHeader("If-Match") String tag,
                          @RequestBody JsonNode body) {
        var heroes = body.path("heroes");
        var ids = validateHeroes(heroes);
        var battle = body.path("battle");
        if (!battle.isNull()) {
            validateBattle(battle,ids);
            if (db.queryForList("""
                    SELECT id FROM game_session WHERE campaign_id=? AND id=? AND status='ACTIVE' FOR SHARE
                    """, UUID.class, campaign, id(battle,"session")).isEmpty())
                throw new ResponseStatusException(CONFLICT,"Игра уже не активна. Обновите страницу.");
        }
        var versions = db.queryForList("""
            UPDATE campaign SET heroes=?::jsonb,battle=?::jsonb,party_version=party_version+1
            WHERE id=? AND party_version::text=? RETURNING party_version
            """,Long.class,heroes.toString(),battle.isNull()?null:battle.toString(),campaign,
            tag.matches("\"[0-9]+\"") ? tag.substring(1,tag.length()-1) : "");
        if (versions.isEmpty()) throw new ResponseStatusException(PRECONDITION_FAILED,
            "Группа изменилась. Перечитайте данные перед сохранением.");
        return Map.of("version",versions.getFirst());
    }

    static Set<UUID> validateHeroes(JsonNode heroes) {
        if (!heroes.isArray() || heroes.size()>50 || heroes.toString().length()>2_000_000)
            throw invalid("Проверьте состав группы и размер листов");
        Set<UUID> ids = new HashSet<>();
        for (var h : heroes) {
            if (!ids.add(id(h,"id"))) throw invalid("Повтор персонажа");
            stats(h);
            number(h,"level",1,20);
            number(h,"speed",0,999);
            number(h,"bonus",-30,99);
            number(h,"passive",0,99);
            for (String key : List.of("player","role","ancestry","background")) field(h,key,120);
            for (String key : List.of("skills","gear","spells","notes","features")) field(h,key,6000);
            for (String key : List.of("str","dex","con","int","wis","cha")) number(h,key,1,30);
        }
        return ids;
    }

    private static void validateBattle(JsonNode b, Set<UUID> heroes) {
        var rows = b.path("rows");
        if (!rows.isArray() || rows.isEmpty() || rows.size()>100 || b.toString().length()>200_000)
            throw invalid("В бою может быть от 1 до 100 участников");
        number(b,"round",1,999999);
        Set<UUID> ids = new HashSet<>();
        for (var row : rows) {
            UUID key = id(row,"id");
            if (!ids.add(key)) throw invalid("Повтор участника");
            if (!heroes.contains(key)) stats(row);
            if (row.has("bonus")) number(row,"bonus",-30,99);
            if (row.has("source")) field(row,"source",600);
            number(row,"initiative",-99,999);
            field(row,"condition",120);
        }
        if (!ids.contains(id(b,"current"))) throw invalid("Не найден участник хода");
    }

    private static void stats(JsonNode row) {
        required(field(row,"name",120),120);
        number(row,"ac",0,99);
        number(row,"maxHp",1,9999);
        number(row,"hp",0,row.path("maxHp").asInt());
        number(row,"temp",0,9999);
    }

    private static String field(JsonNode row,String key,int limit) {
        if (!row.path(key).isTextual()) throw invalid("Проверьте поле " + key);
        return optional(row.get(key).textValue(),limit);
    }

    private static UUID id(JsonNode row,String key) {
        String value = field(row,key,36);
        try {
            UUID id = UUID.fromString(value);
            if (id.toString().equals(value)) return id;
        } catch (IllegalArgumentException ignored) {}
        throw invalid("Неверный идентификатор участника");
    }

    private static void number(JsonNode row,String key,int min,int max) {
        var value = row.path(key);
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.asInt()<min || value.asInt()>max)
            throw invalid("Проверьте значение " + key);
    }
}
