package local.helper;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static local.helper.Game.*;
import static org.springframework.http.HttpStatus.*;

@Component
class CampaignArchive {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final Snapshots snapshots;

    CampaignArchive(JdbcTemplate db,ObjectMapper json,Snapshots snapshots) {
        this.db=db;
        this.json=json;
        this.snapshots=snapshots;
    }

    private JsonNode parse(String value) {
        try { return json.readTree(value); }
        catch(JsonProcessingException e) {throw new IllegalStateException(e);}
    }

    private List<JsonNode> rows(String sql,UUID campaign) {
        return db.query(sql,(rs,n)->parse(rs.getString(1)),campaign);
    }

    byte[] export(UUID campaign) {
        var names=db.queryForList("SELECT name FROM campaign WHERE id=?",String.class,campaign);
        if(names.isEmpty()) throw new ResponseStatusException(NOT_FOUND,"Кампания не найдена");
        ObjectNode bundle=json.createObjectNode().put("format","session-helper/1").put("name",names.getFirst());
        bundle.set("heroes",json.valueToTree(rows("SELECT jsonb_array_elements(heroes) FROM campaign WHERE id=?",campaign)));
        bundle.set("objects",json.valueToTree(rows("SELECT to_jsonb(w)-'campaign_id' FROM world_revision w WHERE campaign_id=?",campaign)));
        bundle.set("quests",json.valueToTree(rows("SELECT to_jsonb(q)-'campaign_id' FROM quest_revision q WHERE campaign_id=?",campaign)));
        bundle.set("templates",json.valueToTree(rows("SELECT to_jsonb(t)-'campaign_id' FROM plan_template t WHERE campaign_id=?",campaign)));
        var sessions=rows("""
            SELECT (to_jsonb(s)-'campaign_id'-'owner_id') || jsonb_build_object(
              'journal',coalesce((SELECT jsonb_agg(to_jsonb(e)-'session_id' ORDER BY seq) FROM journal_entry e WHERE session_id=s.id),'[]'),
              'cards',coalesce((SELECT jsonb_agg(data) FROM session_card WHERE session_id=s.id),'[]'),
              'references',coalesce((SELECT jsonb_agg(to_jsonb(r)-'session_id'-'retry_at') FROM session_reference r WHERE session_id=s.id),'[]'))
            FROM game_session s WHERE campaign_id=?
            """,campaign);
        bundle.set("sessions",json.valueToTree(sessions));
        // Omit removed pictures and uploads which were never committed to a plan.
        var used=new HashSet<UUID>();
        for(String group:List.of("sessions","templates")) for(var row:bundle.path(group))
            for(var page:row.path("plan").path("pages")) for(var pic:page.path("pictures"))
                used.add(uuid(pic,"imageId"));
        var images=bundle.putArray("images");
        long imageBytes=0;
        for(var id:used) {
            byte[] data=db.queryForObject("SELECT content FROM campaign_image WHERE campaign_id=? AND id=?",byte[].class,campaign,id);
            imageBytes+=4L*((data.length+2)/3);
            if(imageBytes>64*1024*1024) throw new ResponseStatusException(PAYLOAD_TOO_LARGE,"Архив превышает 64 МиБ");
            images.addObject().put("id",id.toString()).put("content",data);
        }
        try {
            var data=json.writeValueAsBytes(bundle);
            if(data.length>64*1024*1024) throw new ResponseStatusException(PAYLOAD_TOO_LARGE,"Архив превышает 64 МиБ");
            return data;
        } catch(JsonProcessingException e) {throw new IllegalStateException(e);}
    }

    private static UUID uuid(JsonNode row,String field) {
        return UUID.fromString(row.path(field).asText());
    }

    private static JsonNode array(JsonNode row,String field) {
        if(!row.path(field).isArray()) throw invalid("В архиве отсутствует список "+field);
        return row.path(field);
    }

    private static String text(JsonNode row,String field,int limit) {
        return required(row.path(field).textValue(),limit);
    }

    private Plan plan(UUID campaign,JsonNode row) {
        Plan plan=json.convertValue(row.path("plan"),Plan.class);
        if(plan==null) throw invalid("Отсутствует план");
        plan.validate();
        Media.check(db,campaign,plan);
        var pins=plan.pinned();
        int size=row.path("plan").toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        for(var card:array(row,"cards")) {
            if(!pins.remove(uuid(card,"id")) || card.path("revision").asInt()<1 ||
               !card.path("details").isObject() || !card.path("tags").isArray() ||
               !card.path("customFields").isArray() || !Set.of("MONSTER","ITEM","SPELL","ABILITY").contains(card.path("type").asText()))
                throw invalid("Повреждённая карточка");
            size+=card.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        }
        if(!pins.isEmpty()||size>8*1024*1024) throw invalid("Проверьте закрепления и размер плана");
        return plan;
    }

    UUID restore(JsonNode bundle) {
        if(!"session-helper/1".equals(bundle.path("format").asText())) throw invalid("Неизвестный формат кампании");
        try {
            UUID campaign=UUID.randomUUID();
            String name=text(bundle,"name",120);
            db.update("INSERT INTO campaign(id,name,owner_id) VALUES(?,?,?)",campaign,name,Access.user());
            if (bundle.has("heroes")) {
                PartyApi.validateHeroes(bundle.get("heroes"));
                db.update("UPDATE campaign SET heroes=?::jsonb WHERE id=?",bundle.get("heroes").toString(),campaign);
            }
            for(var image:array(bundle,"images"))
                Media.put(db,campaign,uuid(image,"id"),Base64.getDecoder().decode(image.path("content").asText()));
            Set<UUID> known=new HashSet<>();
            for(var o:array(bundle,"objects")) known.add(uuid(o,"id"));
            for(var o:bundle.path("objects")) {
                for(var link:array(o,"links")) {
                    if(!known.contains(uuid(link,"target"))) throw invalid("Не найдена цель связи");
                    text(link,"label",120);
                }
                db.update("""
                    INSERT INTO world_revision(campaign_id,id,version,kind,name,description,links)
                    VALUES(?,?,?,?,?,?,?::jsonb)
                    """,campaign,uuid(o,"id"),o.path("version").asLong(),text(o,"kind",8),text(o,"name",120),
                    optional(o.path("description").asText(""),8000),o.path("links").toString());
            }
            Map<UUID,UUID> ids=new HashMap<>();
            for(var game:array(bundle,"sessions")) {
                UUID id=UUID.randomUUID();
                if(ids.put(uuid(game,"id"),id)!=null) throw invalid("Повтор сессии");
                restoreGame(campaign,name,id,game);
            }
            for(var t:array(bundle,"templates")) {
                Plan plan=plan(campaign,t);
                if(t.path("scene").asBoolean() && (plan.pages().size()!=1 || !plan.globalPins().isEmpty()))
                    throw invalid("Ошибка в шаблоне сцены");
                db.update("""
                    INSERT INTO plan_template(id,campaign_id,name,scene,plan,cards,created_at)
                    VALUES(?,?,?,?,?::jsonb,?::jsonb,?::timestamptz)
                    """,UUID.randomUUID(),campaign,text(t,"name",120),t.path("scene").asBoolean(),
                    json.valueToTree(plan).toString(),t.path("cards").toString(),text(t,"created_at",64));
            }
            for(var q:array(bundle,"quests")) {
                UUID session=null;
                if(!q.path("session_id").isNull()) {
                    session=ids.get(uuid(q,"session_id"));
                    if(session==null) throw invalid("Нет сессии квеста");
                }
                Adventure.validate(json.convertValue(q.path("data"),Adventure.Quest.class));
                db.update("""
                    INSERT INTO quest_revision(campaign_id,id,version,session_id,recorded_at,data)
                    VALUES(?,?,?,?,?::timestamptz,?::jsonb)
                    """,campaign,uuid(q,"id"),q.path("version").asLong(),session,text(q,"recorded_at",64),q.path("data").toString());
            }
            return campaign;
        } catch(IllegalArgumentException|DataIntegrityViolationException e) {
            throw invalid("Повреждённый архив кампании. Импорт отменён");
        }
    }

    private void restoreGame(UUID campaign,String name,UUID id,JsonNode row) {
        var plan=plan(campaign,row);
        String status=text(row,"status",16);
        var journal=array(row,"journal");
        long version=row.path("version").asLong();
        if(version<1 || journal.size()!=row.path("last_seq").asLong() || !row.has("progress"))
            throw invalid("Неверная версия или длина журнала");
        if(status.equals("DRAFT")) {
            if(!row.path("progress").isNull() || !journal.isEmpty()) throw invalid("Неверный черновик");
        } else {
            var progress=json.convertValue(row.path("progress"),Progress.class);
            if(progress==null || progress.currentPageId==null || progress.pageStates==null ||
               progress.checkedItemIds==null || progress.backStack==null ||
               !"STARTED".equals(journal.path(0).path("type").asText()) ||
               status.equals("FINISHED")!=journal.path(journal.size()-1).path("type").asText().equals("FINISHED"))
                throw invalid("Проверьте прогресс сессии");
            plan.page(progress.currentPageId);
            progress.backStack.forEach(plan::page);
            if(progress.masterNotes==null) throw invalid("Неверные заметки мастера");
            progress.masterNotes.forEach((page,value)->{plan.page(page);required(value,8000);});
            if(status.equals("ACTIVE") && Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS(SELECT FROM game_session WHERE status='ACTIVE' AND owner_id=?)",Boolean.class,Access.user())))
                throw new ResponseStatusException(CONFLICT,"Завершите текущую игру перед импортом активной сессии");
        }
        db.update("""
            INSERT INTO game_session(id,campaign_id,title,version,status,plan,progress,last_seq,summary,updated_at)
            VALUES(?,?,?,?,?,?::jsonb,?::jsonb,?,?,?::timestamptz)
            """,id,campaign,text(row,"title",120),version,status,json.valueToTree(plan).toString(),
            status.equals("DRAFT")?null:row.path("progress").toString(),journal.size(),
            optional(row.path("summary").asText(""),8000),text(row,"updated_at",64));
        int seq=0;
        for(var event:journal) {
            if(event.path("seq").asInt()!=++seq || !event.path("payload").isObject()) throw invalid("Ошибка журнала");
            UUID page=event.path("page_id").isNull()?null:uuid(event,"page_id");
            if(page!=null) plan.page(page);
            String type=text(event,"type",40);
            if(type.equals("NOTE_ADDED")||type.equals("NOTE_EDITED")) {
                uuid(event.path("payload"),"noteId");
                text(event.path("payload"),"text",8000);
            }
            db.update("""
                INSERT INTO journal_entry(session_id,seq,at,page_id,type,payload) VALUES(?,?,?::timestamptz,?,?,?::jsonb)
                """,id,seq,text(event,"at",64),page,type,event.path("payload").toString());
        }
        for(var ref:array(row,"references")) {
            String target=text(ref,"target",230);
            if(!target.matches("(srd:[a-z0-9._-]{1,180}/(ru|en)|card:[a-f0-9-]{36})/[1-9][0-9]{0,8}"))
                throw invalid("Некорректная ссылка");
            var data=ref.path("data");
            if(!data.isNull()) {
                String key=(target.startsWith("srd:")?"srd:"+data.path("id").asText()+"/"+data.path("locale").asText():
                    "card:"+data.path("id").asText())+"/"+data.path("revision").asInt();
                if(!target.equals(key)) throw invalid("Редакция ссылки не совпадает");
            }
            db.update("INSERT INTO session_reference(session_id,target,data) VALUES(?,?,?::jsonb)",id,target,data.isNull()?null:data.toString());
        }
        for(var card:row.path("cards")) snapshots.put(id,uuid(card,"id"),card);
        snapshots.collect(id,row.path("plan").toString());
        if(status.equals("FINISHED")) db.update("""
            INSERT INTO finished_outbox(session_id,source_version,finished_at,campaign_name)
            SELECT id,version,updated_at,? FROM game_session WHERE id=?
            """,name,id);
    }
}
