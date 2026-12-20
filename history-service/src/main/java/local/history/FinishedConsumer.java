package local.history;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;

@Component
class FinishedConsumer {
    static final String TOPIC="session.finished.v1";
    record Finished(UUID eventId,String type,int schemaVersion,Instant occurredAt,UUID sessionId,long sourceVersion) {}

    private final Indexer indexer;
    private final KafkaListenerEndpointRegistry registry;
    private final KafkaTemplate<String,String> kafka;
    private final ObjectMapper json;

    FinishedConsumer(Indexer indexer,KafkaListenerEndpointRegistry registry,KafkaTemplate<String,String> kafka,ObjectMapper json) {
        this.indexer=indexer;
        this.registry=registry;
        this.kafka=kafka;
        this.json=json;
    }

    @Scheduled(fixedDelay=10000)
    void connect() {
        var listener=registry.getListenerContainer("history-index-v1");
        if(listener==null||listener.isRunning()) return;
        try {listener.start();}
        catch(RuntimeException e) {
            listener.stop();
            LoggerFactory.getLogger(getClass()).warn("Kafka unavailable, retrying subscription");
        }
    }

    @KafkaListener(id="history-index-v1",topics=TOPIC,autoStartup="false")
    void receive(ConsumerRecord<String,String> record) throws Exception {
        Finished event;
        try {
            event=json.readValue(record.value(),Finished.class);
        } catch(JsonProcessingException|IllegalArgumentException e) {
            reject(record,"INVALID_JSON");
            return;
        }
        if(event==null || event.schemaVersion!=1 || !"SessionFinished".equals(event.type)
            || event.sessionId==null || !event.sessionId.toString().equals(record.key())
            || event.eventId==null || event.occurredAt==null || event.sourceVersion<1) {
            reject(record,"INVALID_EVENT");
            return;
        }
        try {
            indexer.index(new Indexer.Ref(event.sessionId,event.sourceVersion),event.eventId,false);
        } catch(HttpClientErrorException.NotFound e) {
            reject(record,"UNKNOWN_SESSION");
        } catch(IllegalArgumentException e) {
            reject(record,"SOURCE_VERSION_MISMATCH");
        }
    }

    private void reject(ConsumerRecord<String,String> record,String code) throws Exception {
        var failure=new LinkedHashMap<String,Object>();
        failure.put("code",code);
        failure.put("topic",record.topic());
        failure.put("partition",record.partition());
        failure.put("offset",record.offset());
        failure.put("original",record.value());
        kafka.send(TOPIC+".dlq",record.key(),json.writeValueAsString(failure)).get(8,TimeUnit.SECONDS);
        LoggerFactory.getLogger(getClass()).warn("History DLQ {} partition={} offset={}",code,record.partition(),record.offset());
    }
}
