package local.helper;

import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import java.util.concurrent.TimeUnit;

import static org.springframework.http.HttpStatus.NOT_FOUND;

@RestController
@RequestMapping("/internal/v1/finished")
class FinishedSessions {
    private final JdbcTemplate db;
    private final KafkaTemplate<String,String> kafka;

    FinishedSessions(JdbcTemplate db,KafkaTemplate<String,String> kafka) {
        this.db=db;
        this.kafka=kafka;
    }

    @Scheduled(fixedDelay=1000)
    void publish() {
        var rows=db.queryForList("""
            SELECT session_id,json_build_object('type','SessionFinished','schemaVersion',1,
              'sessionId',session_id,'eventId',event_id,'occurredAt',finished_at,
              'sourceVersion',source_version)::text AS body
            FROM finished_outbox WHERE sent_at IS NULL ORDER BY finished_at LIMIT 50
            """);
        for(var row:rows) {
            try {
                kafka.send("session.finished.v1",row.get("session_id").toString(),(String)row.get("body"))
                    .get(8,TimeUnit.SECONDS);
                db.update("UPDATE finished_outbox SET sent_at=now() WHERE session_id=?",row.get("session_id"));
            } catch(InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            } catch(Exception ex) {
                LoggerFactory.getLogger(getClass()).warn("Publication pending for {} ({})",
                    row.get("session_id"),ex.getClass().getSimpleName());
                return;
            }
        }
    }

    @GetMapping
    Map<String,Object> list(@RequestParam(required=false) UUID cursor) {
        var rows=db.queryForList("""
            SELECT session_id AS "sessionId", source_version AS "sourceVersion" FROM finished_outbox
            WHERE ?::uuid IS NULL OR session_id>? ORDER BY session_id LIMIT 101
            """,cursor,cursor);
        return page(rows,"sessionId");
    }

    @GetMapping("/{id}")
    Map<String,Object> summary(@PathVariable UUID id,@RequestParam(required=false) UUID cursor) {
        var result=db.queryForList("""
            SELECT s.id AS "sessionId",s.campaign_id AS "campaignId",f.campaign_name AS "campaignName",
                s.title,s.summary,started.at AS "startedAt",f.finished_at AS "finishedAt",
                f.source_version AS "sourceVersion",p.done AS "doneCount",p.skipped AS "skippedCount",p.pages AS "pageCount"
            FROM finished_outbox f JOIN game_session s ON s.id=f.session_id
            JOIN journal_entry started ON started.session_id=s.id AND started.seq=1
            CROSS JOIN LATERAL (
                SELECT count(*) FILTER(WHERE value='DONE') AS done,
                    count(*) FILTER(WHERE value='SKIPPED') AS skipped,count(*) AS pages
                FROM jsonb_each_text(s.progress->'pageStates')
            ) p WHERE s.id=? AND s.status='FINISHED'
            """,id).stream().findFirst().orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        var notes=db.queryForList("""
            SELECT DISTINCT ON (payload->>'noteId') payload->>'noteId' AS id,payload->>'text' AS text
            FROM journal_entry WHERE session_id=? AND type IN ('NOTE_ADDED','NOTE_EDITED')
              AND (?::uuid IS NULL OR payload->>'noteId'>?::text)
            ORDER BY payload->>'noteId',seq DESC LIMIT 101
            """,id,cursor,cursor);
        result.put("noteTexts",notes.stream().limit(100).map(n->n.get("text")).toList());
        result.put("nextCursor",notes.size()>100?notes.get(99).get("id"):null);
        return result;
    }

    private Map<String,Object> page(List<Map<String,Object>> rows,String key) {
        var result=new LinkedHashMap<String,Object>();
        result.put("items",rows.stream().limit(100).toList());
        result.put("nextCursor",rows.size()>100?rows.get(99).get(key):null);
        return result;
    }
}
