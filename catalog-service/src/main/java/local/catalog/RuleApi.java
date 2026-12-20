package local.catalog;

import java.util.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/rules")
class RuleApi {
    private final JdbcTemplate db;
    private final RuleCache cache;
    private static final Set<String> KINDS=Set.of("RULE","SPELL","MONSTER","ITEM","ABILITY","CONDITION");

    RuleApi(JdbcTemplate db,RuleCache cache) {
        this.db=db;
        this.cache=cache;
    }

    @GetMapping("/mentions")
    List<Map<String,Object>> mentions() {
        return db.query("""
            SELECT id,locale,revision,kind,title,ARRAY(SELECT jsonb_array_elements_text(data->'aliases')) AS aliases FROM rule_revision WHERE current_entry
            UNION ALL
            SELECT id::text,NULL,revision,data->>'type',data->>'name',ARRAY[]::text[]
            FROM card JOIN card_revision USING(id,revision) WHERE NOT archived
            ORDER BY title,id,locale
            """,(rs,n)->{
                Map<String,Object> row=new LinkedHashMap<>();
                for(String field:List.of("id","locale","revision","kind","title")) row.put(field,rs.getObject(field));
                row.put("aliases",rs.getArray("aliases").getArray());
                return row;
            });
    }

    @GetMapping
    Map<String,Object> search(@RequestParam(defaultValue="") String q,
                              @RequestParam(defaultValue="false") boolean content,
                              @RequestParam(defaultValue="") String kind,
                              @RequestParam(defaultValue="ru") String locale,
                              @RequestParam(defaultValue="30") int limit,
                              @RequestParam(defaultValue="0") int cursor) {
        validateLocale(locale);
        if (limit<1 || limit>100 || cursor<0 || q.length()>120 || (!kind.isEmpty()&&!KINDS.contains(kind)))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        String query=q.strip().toLowerCase(Locale.ROOT).replace('ё','е');
        var rows=content && !query.isEmpty()?db.queryForList("""
            WITH hits AS (
                SELECT id,locale,revision,kind,title,section,count(*) OVER() AS total,
                       ts_rank(body_search,terms) AS score
                FROM rule_revision,plainto_tsquery('russian',?) terms
                WHERE current_entry AND (?='' OR kind=?) AND body_search @@ terms
                ORDER BY score DESC,(locale=?) DESC,id,locale LIMIT ? OFFSET ?
            )
            SELECT h.*,ts_headline('russian',r.data->>'body',plainto_tsquery('russian',?),
                   'StartSel=«,StopSel=»,MaxWords=24,MinWords=10') AS snippet
            FROM hits h JOIN rule_revision r USING(id,locale,revision)
            ORDER BY score DESC,(h.locale=?) DESC,h.id,h.locale
            """,query,kind,kind,locale,limit,cursor,query,locale):db.queryForList("""
            SELECT id,locale,revision,kind,title,section,count(*) OVER() AS total
              FROM rule_revision WHERE current_entry AND (?='' OR kind=?)
              AND (strpos(normalized,?)>0 OR strpos(alternatives,?)>0)
              ORDER BY (normalized=?) DESC,(strpos(normalized,?)=1) DESC,(locale=?) DESC,normalized,id,locale
              LIMIT ? OFFSET ?
            """,kind,kind,query,query,query,query,locale,limit,cursor);
        long total=rows.isEmpty()?0:((Number)rows.getFirst().get("total")).longValue();
        rows.forEach(row->row.remove("total"));
        var result=new LinkedHashMap<String,Object>();
        result.put("items",rows);
        result.put("total",total);
        result.put("nextCursor",cursor+rows.size()<total?cursor+rows.size():null);
        return result;
    }

    @GetMapping(value="/{id}/revisions/{revision}",produces=MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> read(@PathVariable String id,@PathVariable int revision,@RequestParam String locale) {
        validateLocale(locale);
        if (!id.matches("[a-z0-9._-]{1,180}") || revision<1)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        String doc=cache.get(id,locale,revision);
        if (doc==null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(doc);
    }

    private void validateLocale(String locale) {
        if (!locale.equals("ru") && !locale.equals("en"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }
}
