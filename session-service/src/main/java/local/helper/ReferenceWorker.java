package local.helper;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.*;

@Component
class ReferenceWorker {
    private final JdbcTemplate db;
    private final Snapshots snapshots;
    private final TransactionTemplate tx;

    ReferenceWorker(JdbcTemplate db,Snapshots snapshots,TransactionTemplate tx) {
        this.db=db;
        this.snapshots=snapshots;
        this.tx=tx;
    }

    record Job(UUID session,String target) {}

    // A short lease avoids keeping database locks across HTTP and survives a restart.
    @Scheduled(fixedDelay=500)
    void fill() {
        for(int i=0;i<16;i++) {
            var jobs=db.query("""
                UPDATE session_reference SET retry_at=now()+interval '10 seconds'
                WHERE (session_id,target) IN (
                    SELECT session_id,target FROM session_reference
                    WHERE data IS NULL AND retry_at<=now()
                    ORDER BY retry_at LIMIT 1 FOR UPDATE SKIP LOCKED
                ) RETURNING session_id,target
                """,(rs,n)->new Job(rs.getObject(1,UUID.class),rs.getString(2)));
            if(jobs.isEmpty()) return;
            var job=jobs.getFirst();
            try {
                String data=load(job);
                if(data==null) { defer(job); continue; }
                tx.executeWithoutResult(status->{
                    int saved=db.update("""
                        UPDATE session_reference SET data=?::jsonb,retry_at=NULL
                        WHERE session_id=? AND target=? AND data IS NULL
                        """,data,job.session,job.target);
                    if(saved==1 && job.target.startsWith("card:")) snapshots.collect(job.session,data);
                });
            } catch(HttpClientErrorException e) {
                defer(job);
            } catch(RestClientException e) {
                return;
            }
        }
    }

    private String load(Job job) {
        // A template can reuse exact revisions even when Catalog is offline.
        var saved=db.queryForList("""
            SELECT r.data::text FROM session_reference r
            JOIN game_session s ON s.id=r.session_id
            WHERE r.target=? AND r.data IS NOT NULL
            AND s.campaign_id=(SELECT campaign_id FROM game_session WHERE id=?)
            LIMIT 1
            """,String.class,job.target,job.session);
        if(!saved.isEmpty()) return saved.getFirst();
        var revision=snapshots.revision(job.target);
        return revision==null?null:revision.toString();
    }

    private void defer(Job job) {
        db.update("""
            UPDATE session_reference SET retry_at=now()+interval '1 day'
            WHERE session_id=? AND target=? AND data IS NULL
            """,job.session,job.target);
    }
}
