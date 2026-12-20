package local.catalog;

import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.util.concurrent.TimeUnit;

@Component
class CatalogEvents {
    static final String TOPIC="catalog.imported.v1";
    private final KafkaTemplate<String,String> kafka;
    private final JdbcTemplate db;
    private final RuleCache cache;
    private final KafkaListenerEndpointRegistry registry;

    CatalogEvents(KafkaTemplate<String,String> kafka,JdbcTemplate db,RuleCache cache,
                  KafkaListenerEndpointRegistry registry) {
        this.kafka=kafka;
        this.db=db;
        this.cache=cache;
        this.registry=registry;
    }

    @Scheduled(fixedDelay=15000)
    void connect() {
        var listener=registry.getListenerContainer("rules-warm-v1");
        if (listener==null || listener.isRunning()) return;
        try {
            listener.start();
        } catch (RuntimeException e) {
            // A failed child consumer can leave the parent marked as running.
            listener.stop();
            LoggerFactory.getLogger(getClass()).warn("Broker unavailable, retrying listener: {}",e.getMessage());
        }
    }

    @Scheduled(fixedDelay=10000)
    void publish() {
        var rows=db.queryForList("""
            SELECT event_id, json_build_object('eventId',event_id,'digest',digest,'schemaVersion',1)::text AS body
            FROM catalog_outbox WHERE sent_at IS NULL ORDER BY created_at LIMIT 10
            """);
        for (var row : rows) {
            try {
                kafka.send(TOPIC,"srd51",(String)row.get("body")).get(8,TimeUnit.SECONDS);
                db.update("UPDATE catalog_outbox SET sent_at=now() WHERE event_id=?",row.get("event_id"));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                LoggerFactory.getLogger(getClass()).warn("Kafka delivery pending: {}",e.getMessage());
                return;
            }
        }
    }

    @KafkaListener(id="rules-warm-v1",topics=TOPIC,autoStartup="false")
    void onImport(String message) {
        // Events are notifications only. Replayed events cannot select an old revision.
        cache.warm();
    }
}
