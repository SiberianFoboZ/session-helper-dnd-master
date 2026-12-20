package local.history;

import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

@RestController
class Rebuild {
    private final Indexer indexer;
    private final AtomicBoolean requested=new AtomicBoolean();
    private boolean initial=true;

    Rebuild(Indexer indexer) {this.indexer=indexer;}

    @PostMapping("/internal/v1/rebuild")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void request() {requested.set(true);}

    @Scheduled(fixedDelay=5000)
    void sync() {
        boolean force=requested.getAndSet(false);
        if(!initial&&!force) return;
        var log=LoggerFactory.getLogger(getClass());
        try {
            int count=0;
            UUID cursor=null;
            do {
                var page=indexer.page(cursor);
                for(var item:page.items()) {
                    indexer.index(item,null,force);
                    count++;
                }
                cursor=page.nextCursor();
            } while(cursor!=null);
            initial=false;
            log.info("History sync complete: {} sessions, force={}",count,force);
        } catch(RuntimeException e) {
            if(force) requested.set(true);
            log.warn("History sync incomplete, retrying ({})",e.getClass().getSimpleName());
        }
    }
}
