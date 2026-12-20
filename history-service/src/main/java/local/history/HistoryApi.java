package local.history;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.http.client.SimpleClientHttpRequestFactory;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/v1/history")
class HistoryApi {
    private final JdbcTemplate db;
    private static final String SELECT="""
        SELECT session_id AS "sessionId",campaign_id AS "campaignId",campaign_name AS "campaignName",
               title,summary,started_at AS "startedAt",finished_at AS "finishedAt",
               done_count AS "doneCount",skipped_count AS "skippedCount",page_count AS "pageCount",
               note_count AS "noteCount",source_version AS "sourceVersion"
        FROM session_index
        """;

    private final RestClient session;

    HistoryApi(JdbcTemplate db,@Value("${session.url:http://session:8080}") String url) {
        this.db=db;
        var factory=new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(5000);
        session=RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }

    @GetMapping("/health")
    void health() {}

    private UUID[] scope(String cookie) {
        if(cookie.isBlank()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        try {
            return Objects.requireNonNull(session.get().uri("/api/v1/auth/scope")
                .header("Cookie",cookie).retrieve()
                .onStatus(status->status.value()==401,(req,res)->{throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);})
                .body(UUID[].class));
        } catch(RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    @GetMapping("/{id}")
    Map<String,Object> detail(@PathVariable UUID id,@RequestHeader(value="Cookie",defaultValue="") String cookie) {
        return db.queryForList(SELECT+"WHERE session_id=? AND campaign_id=ANY(?)",id,scope(cookie)).stream().findFirst()
            .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @GetMapping
    Map<String,Object> list(@RequestHeader(value="Cookie",defaultValue="") String cookie,
            @RequestParam(required=false) UUID campaignId,
            @RequestParam(required=false) Instant from,@RequestParam(required=false) Instant to,
            @RequestParam(defaultValue="") String q,@RequestParam(required=false) String cursor,
            @RequestParam(defaultValue="30") int limit) {
        if(limit<1||limit>100||q.length()>300||from!=null&&to!=null&&!from.isBefore(to))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var args=new ArrayList<Object>();
        String sql=SELECT+"WHERE campaign_id=ANY(?)";
        args.add(scope(cookie));
        if(campaignId!=null) {sql+=" AND campaign_id=?";args.add(campaignId);}
        if(from!=null) {sql+=" AND finished_at>=?";args.add(Timestamp.from(from));}
        if(to!=null) {sql+=" AND finished_at<?";args.add(Timestamp.from(to));}
        if(!q.isBlank()) {
            if(db.queryForObject("SELECT cardinality(history_terms(?))",Integer.class,q)==0)
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY);
            sql+=" AND terms @> history_terms(?)";
            args.add(q);
        }
        if(cursor!=null) {
            sql+=" AND (finished_at,session_id)<(?,?)";
            try {
                String[] values=new String(Base64.getUrlDecoder().decode(cursor),StandardCharsets.UTF_8).split("/",2);
                args.add(Timestamp.from(Instant.parse(values[0])));
                args.add(UUID.fromString(values[1]));
            } catch(RuntimeException ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            }
        }
        args.add(limit+1);
        var rows=db.queryForList(sql+" ORDER BY finished_at DESC,session_id DESC LIMIT ?",args.toArray());
        String next=null;
        if(rows.size()>limit) {
            rows.removeLast();
            var row=rows.getLast();
            String value=((Timestamp)row.get("finishedAt")).toInstant()+"/"+row.get("sessionId");
            next=Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
        }
        var response=new LinkedHashMap<String,Object>();
        response.put("items",rows);
        response.put("nextCursor",next);
        return response;
    }
}
