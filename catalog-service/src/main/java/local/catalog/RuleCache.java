package local.catalog;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class RuleCache {
    private final JdbcTemplate db;
    private final StringRedisTemplate redis;
    private final RuleImporter source;
    private final AtomicLong retryAfter = new AtomicLong();
    private final String prefix;
    private final String marker;
    private volatile boolean ready;
    static final String DOCUMENT="(data || jsonb_build_object('revision',revision))::text";

    RuleCache(JdbcTemplate db,StringRedisTemplate redis,RuleImporter source) {
        this.db=db;
        this.redis=redis;
        this.source=source;
        this.prefix="srd:v1:"+source.namespace+":";
        this.marker=prefix+"warm";
    }

    private String key(String id,String locale,int revision) {
        return prefix+id+":"+locale+":"+revision;
    }

    private boolean paused() {
        return System.currentTimeMillis()<retryAfter.get();
    }

    private void failed(DataAccessException e) {
        ready=false;
        retryAfter.set(System.currentTimeMillis()+5000);
        LoggerFactory.getLogger(getClass()).warn("Redis unavailable, using PostgreSQL ({})",e.getClass().getSimpleName());
    }

    String get(String id,String locale,int revision) {
        String key=key(id,locale,revision);
        if (ready && !paused()) {
            try {
                String value=redis.opsForValue().get(key);
                if (value!=null) return value;
            } catch(DataAccessException e) { failed(e); }
        }
        var rows=db.queryForList("SELECT "+DOCUMENT+" FROM rule_revision WHERE id=? AND locale=? AND revision=?",
            String.class,id,locale,revision);
        if (rows.isEmpty()) return null;
        String value=rows.getFirst();
        if (ready && !paused()) {
            try { redis.opsForValue().set(key,value); }
            catch(DataAccessException e) { failed(e); }
        }
        return value;
    }

    // Also covers an empty Redis after a restart while the broker is unavailable.
    @Scheduled(fixedDelay=15000)
    synchronized void warm() {
        if (paused()) return;
        try {
            if (source.digest.equals(redis.opsForValue().get(marker))) {
                ready=true;
                return;
            }
            var entries=new LinkedHashMap<String,String>();
            db.query("SELECT id,locale,revision,"+DOCUMENT+" FROM rule_revision WHERE current_entry",rs -> {
                entries.put(key(rs.getString(1),rs.getString(2),rs.getInt(3)),rs.getString(4));
            });
            redis.opsForValue().multiSet(entries);
            redis.opsForValue().set(marker,source.digest);
            ready=true;
            LoggerFactory.getLogger(getClass()).info("Warmed {} SRD entries",entries.size());
        } catch(DataAccessException e) { failed(e); }
    }
}
