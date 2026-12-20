package local.history;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;

@Component
class Indexer {
    record Ref(UUID sessionId,long sourceVersion) {}
    record Batch(List<Ref> items,UUID nextCursor) {}
    record Summary(UUID sessionId,long sourceVersion,UUID campaignId,String campaignName,String title,
                   Instant startedAt,Instant finishedAt,String summary,int doneCount,int skippedCount,
                   int pageCount,List<String> noteTexts,UUID nextCursor) {}

    private final RestClient session;
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private static final Pattern REFERENCE=Pattern.compile(
        "\\[([^\\[\\]\\n]{1,300})\\]\\((?:card|srd|world):[a-z0-9./_-]+\\)");

    Indexer(@Value("${session.url:http://session:8080}") String url,JdbcTemplate db,TransactionTemplate tx,ObjectMapper json) {
        var factory=new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(5));
        session=RestClient.builder().baseUrl(url+"/internal/v1/finished").requestFactory(factory).build();
        this.db=db;
        this.tx=tx;
        this.json=json;
    }

    Batch page(UUID cursor) {
        return Objects.requireNonNull(session.get().uri(cursor==null?"":"?cursor="+cursor)
            .retrieve().body(Batch.class));
    }

    static String visibleText(String text) {
        return REFERENCE.matcher(text).replaceAll("$1");
    }

    void index(Ref ref,UUID eventId,boolean force) {
        if(eventId!=null && Boolean.TRUE.equals(db.queryForObject(
            "SELECT EXISTS(SELECT FROM inbox WHERE event_id=?)",Boolean.class,eventId))) return;
        if(!force && Boolean.TRUE.equals(db.queryForObject(
            "SELECT EXISTS(SELECT FROM session_index WHERE session_id=? AND source_version>=?)",
            Boolean.class,ref.sessionId,ref.sourceVersion))) {
            remember(eventId,ref);
            return;
        }

        List<String> documents=new ArrayList<>();
        UUID cursor=null;
        Summary data;
        do {
            data=Objects.requireNonNull(session.get().uri("/"+ref.sessionId+(cursor==null?"":"?cursor="+cursor))
                .retrieve().body(Summary.class));
            if(!ref.sessionId.equals(data.sessionId) || ref.sourceVersion!=data.sourceVersion)
                throw new IllegalArgumentException("SOURCE_VERSION_MISMATCH");
            data.noteTexts.forEach(note->documents.add(visibleText(note)));
            cursor=data.nextCursor;
        } while(cursor!=null);
        int count=documents.size();
        documents.add(data.title);
        documents.add(data.summary);
        persist(data,documents,count,eventId,ref);
    }

    private void remember(UUID eventId,Ref ref) {
        if(eventId!=null) db.update("""
            INSERT INTO inbox(event_id,session_id,source_version) VALUES(?,?,?) ON CONFLICT DO NOTHING
            """,eventId,ref.sessionId,ref.sourceVersion);
    }

    private void persist(Summary s,List<String> docs,int count,UUID eventId,Ref ref) {
        String input;
        try {input=json.writeValueAsString(docs);}
        catch(JsonProcessingException ex) {throw new IllegalStateException(ex);}
        tx.executeWithoutResult(status->{
            db.update("""
                INSERT INTO session_index(session_id,source_version,campaign_id,campaign_name,title,
                    started_at,finished_at,summary,done_count,skipped_count,page_count,note_count,terms)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,ARRAY(
                    SELECT DISTINCT unnest(history_terms(doc)) FROM jsonb_array_elements_text(?::jsonb) AS d(doc)
                ))
                ON CONFLICT(session_id) DO UPDATE SET
                  source_version=excluded.source_version,campaign_id=excluded.campaign_id,
                  campaign_name=excluded.campaign_name,title=excluded.title,started_at=excluded.started_at,
                  finished_at=excluded.finished_at,summary=excluded.summary,done_count=excluded.done_count,
                  skipped_count=excluded.skipped_count,page_count=excluded.page_count,note_count=excluded.note_count,
                  terms=excluded.terms
                WHERE session_index.source_version<=excluded.source_version
                """,s.sessionId,s.sourceVersion,s.campaignId,s.campaignName,s.title,
                java.sql.Timestamp.from(s.startedAt),java.sql.Timestamp.from(s.finishedAt),s.summary,
                s.doneCount,s.skippedCount,s.pageCount,count,input);
            remember(eventId,ref);
        });
    }
}
