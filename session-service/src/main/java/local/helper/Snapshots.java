package local.helper;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.*;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.*;
import static local.helper.Game.*;

@Component
class Snapshots {
    private final RestClient catalog;
    private final JdbcTemplate db;

    Snapshots(JdbcTemplate db,@Value("${catalog.url:http://catalog:8080}") String url) {
        this.db=db;
        var factory=new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(2));
        catalog=RestClient.builder().requestFactory(factory).baseUrl(url).build();
    }

    ObjectNode fetch(UUID cardId,int revision) {
        try {
            ObjectNode card=catalog.get().uri("/api/v1/cards/{id}",cardId).retrieve().body(ObjectNode.class);
            if(card==null || !cardId.toString().equals(card.path("id").asText()))
                throw new ResponseStatusException(BAD_GATEWAY,"Ошибка чтения карточки");
            if(card.path("archived").asBoolean())
                throw new ResponseStatusException(CONFLICT,"Карточка в архиве");
            if(card.path("revision").asInt()!=revision)
                throw new ResponseStatusException(CONFLICT,"Карточка изменилась. Выберите её заново.");
            card.remove(List.of("archived","version"));
            return card;
        } catch(HttpClientErrorException.NotFound e) {
            throw invalid("Карточка не найдена");
        } catch(RestClientException e) {
            throw new ResponseStatusException(SERVICE_UNAVAILABLE,"Справочник недоступен. Сохранённые карточки можно открыть.");
        }
    }

    void collect(UUID session,String content) {
        db.query("SELECT collect_references(?,?::jsonb)",(rs,n)->true,session,content);
    }

    JsonNode revision(String target) {
        var fields=target.split("/");
        String url;
        if(target.matches("srd:[a-z0-9._-]{1,180}/(ru|en)/[1-9][0-9]{0,8}"))
            url="/api/v1/rules/"+fields[0].substring(4)+"/revisions/"+fields[2]+"?locale="+fields[1];
        else if(target.matches("card:[a-f0-9-]{36}/[1-9][0-9]{0,8}"))
            url="/api/v1/cards/"+fields[0].substring(5)+"/revisions/"+fields[1];
        else return null;
        return catalog.get().uri(url).retrieve().body(JsonNode.class);
    }

    void put(UUID session,UUID id,JsonNode card) {
        collect(session,card.toString());
        db.update("""
            INSERT INTO session_card(session_id,card_id,data) VALUES(?,?,?::jsonb)
            ON CONFLICT(session_id,card_id) DO UPDATE SET data=excluded.data
            """,session,id,card.toString());
    }

    List<String> copies(UUID session) {
        return db.queryForList("SELECT data::text FROM session_card WHERE session_id=? ORDER BY card_id",
            String.class,session);
    }

    void save(UUID session,Plan plan,String body) {
        plan.validate();
        if(plan.pages().stream().anyMatch(p->!p.pictures().isEmpty())) {
            UUID campaign=db.queryForObject("SELECT campaign_id FROM game_session WHERE id=?",UUID.class,session);
            Media.check(db,campaign,plan);
        }
        var ids=plan.pinned();
        var stored=new HashSet<>(db.queryForList("SELECT card_id FROM session_card WHERE session_id=?",UUID.class,session));
        if(!stored.containsAll(ids)) throw invalid("Сначала закрепите карточку через справочник");
        stored.removeAll(ids);
        if(!stored.isEmpty()) db.batchUpdate("DELETE FROM session_card WHERE session_id=? AND card_id=?",
            stored.stream().map(id->new Object[]{session,id}).toList());
        long size=db.queryForObject("""
            SELECT coalesce(sum(octet_length(data::text)),0) FROM session_card WHERE session_id=?
            """,Long.class,session);
        if(size+body.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>8*1024*1024)
            throw new ResponseStatusException(PAYLOAD_TOO_LARGE,"План с карточками больше 8 МиБ");
        collect(session,body);
        db.update("UPDATE game_session SET plan=?::jsonb,version=version+1,updated_at=now() WHERE id=?",body,session);
    }
}
