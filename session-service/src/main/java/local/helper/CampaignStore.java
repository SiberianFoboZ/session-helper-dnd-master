package local.helper;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

import static local.helper.Game.*;
import static org.springframework.http.HttpStatus.*;

@Component
class CampaignStore {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final Snapshots snapshots;

    CampaignStore(JdbcTemplate db,ObjectMapper json,Snapshots snapshots) {
        this.db=db;
        this.json=json;
        this.snapshots=snapshots;
    }

    record Link(UUID target,String label) {}
    record ObjectForm(String kind,String name,String description,List<Link> links) {}
    record Template(String name,UUID pageId) {}
    record Draft(String title,UUID sessionId,UUID templateId) {}
    record Scene(UUID templateId) {}
    record Material(Plan plan,List<JsonNode> cards) {}

    private String encode(Object value) {
        try { return json.writeValueAsString(value); }
        catch(JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    private <T> T decode(String data,Class<T> type) {
        try { return json.readValue(data,type); }
        catch(JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    List<JsonNode> objects(UUID campaign,UUID id,Long version) {
        return db.query("""
            SELECT DISTINCT ON (id) jsonb_build_object('id',id,'version',version,'kind',kind,
                'name',name,'description',description,'links',links)::text
            FROM world_revision WHERE campaign_id=? AND (?::uuid IS NULL OR id=?)
                AND (?::bigint IS NULL OR version=?) ORDER BY id,version DESC
            """,(rs,n)->decode(rs.getString(1),JsonNode.class),campaign,id,id,version,version);
    }

    long saveObject(UUID campaign,UUID id,String tag,ObjectForm form) {
        if(db.queryForList("SELECT id FROM campaign WHERE id=? FOR UPDATE",UUID.class,campaign).isEmpty())
            throw invalid("Кампания не найдена");
        long version=db.queryForObject("""
            SELECT coalesce(max(version),0) FROM world_revision WHERE campaign_id=? AND id=?
            """,Long.class,campaign,id);
        if(tag!=null && version==0) throw new ResponseStatusException(NOT_FOUND,"Объект не найден");
        if(tag!=null && !tag.equals("\""+version+"\""))
            throw new ResponseStatusException(PRECONDITION_FAILED,"Объект изменился. Откройте его заново.");
        if(!Set.of("PC","NPC","PLACE").contains(required(form.kind,8))) throw invalid("Неизвестный тип");
        var links=form.links==null?List.<Link>of():form.links;
        if(links.size()>100) throw invalid("Допустимо до 100 связей");
        Set<UUID> targets=new HashSet<>();
        for(Link link:links) {
            if(link==null || link.target==null || id.equals(link.target) || !targets.add(link.target))
                throw invalid("Проверьте цели связей");
            required(link.label,120);
        }
        if(!targets.isEmpty()) {
            var known=db.queryForList("SELECT DISTINCT id FROM world_revision WHERE campaign_id=?",UUID.class,campaign);
            if(!known.containsAll(targets)) throw invalid("Выберите объекты этой кампании");
        }
        db.update("INSERT INTO world_revision(campaign_id,id,version,kind,name,description,links) VALUES(?,?,?,?,?,?,?::jsonb)",
            campaign,id,version+1,form.kind,required(form.name,120).strip(),optional(form.description,8000),encode(links));
        return version+1;
    }

    List<Map<String,Object>> events(UUID campaign,int cursor) {
        return db.queryForList("""
            SELECT e.at,e.type,e.seq,s.id AS "sessionId",s.title,
                CASE WHEN e.type='FINISHED' THEN s.summary
                     WHEN e.type='NOTE_ADDED' THEN coalesce(last_edit.payload,e.payload)->>'text' END AS text
            FROM journal_entry e JOIN game_session s ON s.id=e.session_id
            LEFT JOIN LATERAL (
                SELECT j.payload FROM journal_entry j WHERE e.type='NOTE_ADDED' AND j.session_id=e.session_id
                    AND j.type='NOTE_EDITED' AND j.payload->>'noteId'=e.payload->>'noteId'
                ORDER BY j.seq DESC LIMIT 1
            ) last_edit ON true
            WHERE s.campaign_id=? AND e.type IN ('STARTED','NOTE_ADDED','FINISHED')
            ORDER BY e.at DESC,e.session_id,e.seq DESC LIMIT 51 OFFSET ?
            """,campaign,cursor);
    }

    List<Map<String,Object>> templates(UUID campaign) {
        return db.queryForList("""
            SELECT id,name,scene,jsonb_array_length(plan->'pages') AS pages
            FROM plan_template WHERE campaign_id=? ORDER BY created_at DESC,id
            """,campaign);
    }

    private Material source(UUID campaign,UUID session,UUID template) {
        if((session==null)==(template==null)) throw invalid("Выберите одну основу");
        String sql=session!=null?"""
            SELECT plan,coalesce((SELECT jsonb_agg(data) FROM session_card WHERE session_id=s.id),'[]')
            FROM game_session s WHERE campaign_id=? AND id=?
            """:"SELECT plan,cards FROM plan_template WHERE campaign_id=? AND id=?";
        return db.query(sql,(rs,n)->new Material(decode(rs.getString(1),Plan.class),
            Arrays.asList(decode(rs.getString(2),JsonNode[].class))),campaign,session!=null?session:template)
            .stream().findFirst().orElseThrow(()->invalid("Основа не найдена в кампании"));
    }

    UUID template(UUID session,Template form) {
        UUID campaign=db.queryForObject("SELECT campaign_id FROM game_session WHERE id=?",UUID.class,session);
        var original=source(campaign,session,null);
        Plan plan=original.plan;
        if(form.pageId!=null) {
            Page p=plan.page(form.pageId);
            plan=new Plan(List.of(new Page(p.id(),p.title(),p.text(),p.items(),List.of(),p.pins(),p.secret(),p.pictures(),p.enemies())));
        }
        var pins=plan.pinned();
        var cards=original.cards.stream().filter(c->pins.contains(UUID.fromString(c.path("id").asText()))).toList();
        UUID id=UUID.randomUUID();
        db.update("INSERT INTO plan_template(id,campaign_id,name,scene,plan,cards) VALUES(?,?,?,?,?::jsonb,?::jsonb)",
            id,campaign,required(form.name,120).strip(),form.pageId!=null,encode(plan),encode(cards));
        return id;
    }

    private Plan copy(Plan plan) {
        Map<UUID,UUID> ids=new HashMap<>();
        for(Page p:plan.pages()) ids.put(p.id(),UUID.randomUUID());
        return new Plan(plan.pages().stream().map(p->new Page(ids.get(p.id()),p.title(),p.text(),
            p.items().stream().map(i->new Item(UUID.randomUUID(),i.text())).toList(),
            p.links().stream().map(ids::get).toList(),p.pins(),p.secret(),p.pictures(),p.enemies())).toList(),plan.globalPins());
    }

    private void install(UUID session,Material material) {
        for(var card:material.cards) snapshots.put(session,UUID.fromString(card.path("id").asText()),card);
    }

    UUID draft(UUID campaign,Draft form) {
        var original=source(campaign,form.sessionId,form.templateId);
        UUID id=UUID.randomUUID();
        var plan=copy(original.plan);
        plan.validate();
        String body=encode(plan);
        db.update("INSERT INTO game_session(id,campaign_id,title,plan) VALUES(?,?,?,?::jsonb)",
            id,campaign,required(form.title,120).strip(),body);
        install(id,original);
        snapshots.collect(id,body);
        return id;
    }

    void append(UUID session,Plan plan,UUID template) {
        var ids=db.queryForList("""
            SELECT s.campaign_id FROM game_session s JOIN plan_template t ON s.campaign_id=t.campaign_id
            WHERE s.id=? AND t.id=? AND t.scene
            """,UUID.class,session,template);
        if(ids.isEmpty()) throw invalid("Выберите шаблон сцены этой кампании");
        Material scene=source(ids.getFirst(),null,template);
        var pages=new ArrayList<>(plan.pages());
        pages.addAll(copy(scene.plan).pages());
        var merged=new Plan(pages,plan.globalPins());
        var existing=plan.pinned();
        for(var card:scene.cards) {
            UUID id=UUID.fromString(card.path("id").asText());
            if(existing.contains(id)) {
                var revision=db.queryForObject("""
                    SELECT (data->>'revision')::integer FROM session_card WHERE session_id=? AND card_id=?
                    """,Integer.class,session,id);
                if(revision!=card.path("revision").asInt()) throw invalid("В плане закреплена другая редакция карточки "+card.path("name").asText());
            } else snapshots.put(session,id,card);
        }
        snapshots.save(session,merged,encode(merged));
    }
}
