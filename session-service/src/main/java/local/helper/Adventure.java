package local.helper;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import static local.helper.Game.*;
import static org.springframework.http.HttpStatus.*;

@Component
class Adventure {
    record Stage(String title,String condition,boolean done) {}
    record Quest(String thread,String title,List<Stage> stages,String note) {}
    record Change(UUID sessionId,Quest quest) {}
    private final JdbcTemplate db;
    private final ObjectMapper json;

    Adventure(JdbcTemplate db,ObjectMapper json) {
        this.db=db;
        this.json=json;
    }

    private <T> T decode(String data,Class<T> type) {
        try { return json.readValue(data,type); }
        catch(JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    static void validate(Quest q) {
        if(q==null || q.stages==null || q.stages.isEmpty() || q.stages.size()>50)
            throw invalid("Добавьте от 1 до 50 этапов");
        required(q.thread,120);
        required(q.title,120);
        optional(q.note,2000);
        boolean open=false;
        for(Stage step:q.stages) {
            if(step==null) throw invalid("Пустой этап");
            required(step.title,120);
            required(step.condition,500);
            if(open && step.done) throw invalid("Сначала завершите предыдущие этапы");
            if(!step.done) open=true;
        }
    }

    long save(UUID campaign,UUID id,String tag,Change change) {
        Quest q=change.quest;
        validate(q);
        if(db.queryForList("SELECT id FROM campaign WHERE id=? FOR UPDATE",UUID.class,campaign).isEmpty())
            throw invalid("Кампания не найдена");
        if(change.sessionId!=null && db.queryForList("""
            SELECT id FROM game_session WHERE id=? AND campaign_id=? AND status<>'FINISHED' FOR UPDATE
            """,UUID.class,change.sessionId,campaign).isEmpty())
            throw invalid("Выберите незавершённую сессию этой кампании");
        long version=db.queryForObject("""
            SELECT coalesce(max(version),0) FROM quest_revision WHERE campaign_id=? AND id=?
            """,Long.class,campaign,id);
        if(tag!=null && version==0) throw new ResponseStatusException(NOT_FOUND,"Квест не найден");
        if(tag!=null && !tag.equals("\""+version+"\""))
            throw new ResponseStatusException(PRECONDITION_FAILED,"Квест изменился. Перечитайте список.");
        try {
            db.update("""
                INSERT INTO quest_revision(campaign_id,id,version,session_id,data) VALUES(?,?,?,?,?::jsonb)
                """,campaign,id,version+1,change.sessionId,json.writeValueAsString(q));
        } catch(JsonProcessingException e) { throw new IllegalStateException(e); }
        return version+1;
    }

    record Revision(UUID id,long version,UUID sessionId,String sessionTitle,java.time.Instant at,Quest quest) {}

    List<Revision> quests(UUID campaign,UUID id,UUID session) {
        // Keep every revision for history, only the newest per quest for lists and recaps.
        return db.query("""
            SELECT * FROM (
                SELECT q.id,q.version,q.session_id,s.title,q.recorded_at,q.data,
                    row_number() OVER(PARTITION BY q.id ORDER BY q.version DESC) AS position
                FROM quest_revision q LEFT JOIN game_session s ON s.id=q.session_id
                WHERE q.campaign_id=? AND (?::uuid IS NULL OR q.id=?)
                    AND (?::uuid IS NULL OR q.session_id=?)
            ) latest WHERE position=1 OR ?::uuid IS NOT NULL ORDER BY recorded_at DESC, version DESC
            """,(rs,n)->new Revision(rs.getObject(1,UUID.class),rs.getLong(2),rs.getObject(3,UUID.class),
                rs.getString(4),rs.getTimestamp(5).toInstant(),decode(rs.getString(6),Quest.class)),
                campaign,id,id,session,session,id);
    }

    record Recap(UUID id,String title,String summary,List<String> done,List<String> skipped,
                 List<String> remaining,List<String> notes,List<Revision> quests) {}

    Optional<Recap> recap(UUID session) {
        var games=db.queryForList("""
            SELECT prev.id,prev.campaign_id,prev.title,prev.summary,prev.plan::text,prev.progress::text
            FROM game_session current_game JOIN game_session prev ON prev.campaign_id=current_game.campaign_id
            WHERE current_game.id=? AND prev.id<>current_game.id AND prev.status='FINISHED'
              AND prev.updated_at < coalesce((SELECT at FROM journal_entry WHERE session_id=current_game.id
                  AND seq=1),'infinity'::timestamptz)
            ORDER BY prev.updated_at DESC,prev.id DESC LIMIT 1
            """,session);
        if(games.isEmpty()) return Optional.empty();
        var row=games.getFirst();
        UUID id=(UUID)row.get("id");
        var plan=decode((String)row.get("plan"),Plan.class);
        var progress=decode((String)row.get("progress"),Progress.class);
        List<String> done=new ArrayList<>(),skipped=new ArrayList<>(),remaining=new ArrayList<>();
        for(Page p:plan.pages()) {
            switch(progress.pageStates.getOrDefault(p.id(),"NOT_STARTED")) {
                case "DONE" -> done.add(p.title());
                case "SKIPPED" -> skipped.add(p.title());
                default -> remaining.add(p.title());
            }
        }
        var notes=db.queryForList("""
            SELECT (SELECT j.payload->>'text' FROM journal_entry j WHERE j.session_id=e.session_id
                    AND j.type IN ('NOTE_ADDED','NOTE_EDITED') AND j.payload->>'noteId'=e.payload->>'noteId'
                    ORDER BY j.seq DESC LIMIT 1)
            FROM journal_entry e WHERE e.session_id=? AND e.type='NOTE_ADDED' ORDER BY e.seq DESC LIMIT 5
            """,String.class,id);
        return Optional.of(new Recap(id,(String)row.get("title"),(String)row.get("summary"),done,skipped,remaining,
            notes.reversed(),quests((UUID)row.get("campaign_id"),null,id)));
    }
}
