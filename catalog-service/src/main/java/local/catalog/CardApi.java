package local.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;
import static local.catalog.CardValidation.*;

@RestController
@RequestMapping("/api/v1/cards")
class CardApi {
    private final JdbcTemplate db;

    CardApi(JdbcTemplate db) { this.db=db; }

    @GetMapping
    Map<String,Object> list(@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="") String type,
                            @RequestParam(defaultValue="") String tag,@RequestParam(defaultValue="false") boolean archived,
                            @RequestParam(defaultValue="0") int cursor,@RequestParam(defaultValue="30") int limit) {
        if (cursor<0 || limit<1 || limit>100 || q.length()>120 || tag.length()>40)
            throw new ResponseStatusException(BAD_REQUEST);
        var items=db.query("""
            SELECT id,version,revision,archived,data->>'name' AS name,data->>'type' AS type,
              left(data->>'description',160) AS description,ARRAY(SELECT jsonb_array_elements_text(data->'tags')) AS tags
            FROM card JOIN card_revision USING(id,revision)
            WHERE archived=? AND (?='' OR data->>'type'=?)
            AND strpos(lower(data->>'name'),lower(?))>0
            AND (?='' OR EXISTS(SELECT FROM jsonb_array_elements_text(data->'tags') t WHERE lower(t)=lower(?)))
            ORDER BY lower(data->>'name'),id LIMIT ? OFFSET ?
            """,(rs,n)->Map.of("id",rs.getObject("id"),"version",rs.getLong("version"),
                "revision",rs.getInt("revision"),"archived",rs.getBoolean("archived"),
                "name",rs.getString("name"),"type",rs.getString("type"),"description",rs.getString("description"),
                "tags",rs.getArray("tags").getArray()),archived,type,type,q.strip(),tag.strip(),tag.strip(),limit+1,cursor);
        var result=new LinkedHashMap<String,Object>();
        result.put("nextCursor",items.size()>limit?cursor+limit:null);
        result.put("items",items.subList(0,Math.min(limit,items.size())));
        return result;
    }

    @GetMapping(value="/{id}",produces=MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> current(@PathVariable UUID id) {
        return db.query("""
            SELECT (data || jsonb_build_object('id',id,'version',version,'revision',revision,'archived',archived))::text,version
            FROM card JOIN card_revision USING(id,revision) WHERE id=?
            """,(rs,n)->ResponseEntity.ok().eTag(rs.getString(2)).body(rs.getString(1)),id)
            .stream().findFirst().orElseThrow(()->new ResponseStatusException(NOT_FOUND));
    }

    @GetMapping(value="/{id}/revisions/{revision}",produces=MediaType.APPLICATION_JSON_VALUE)
    String revision(@PathVariable UUID id,@PathVariable int revision) {
        return db.queryForList("""
            SELECT (data || jsonb_build_object('id',id,'revision',revision))::text
            FROM card_revision WHERE id=? AND revision=?
            """,String.class,id,revision).stream().findFirst().orElseThrow(()->new ResponseStatusException(NOT_FOUND));
    }

    @PostMapping("/book")
    @Transactional
    public Map<String,Object> book(@RequestHeader("Idempotency-Key") UUID key,@RequestBody List<JsonNode> forms) {
        check(!forms.isEmpty()&&forms.size()<=500,"cards","Допустимо до 500 карточек");
        var items=new ArrayList<Map<String,Object>>();
        for(int i=0;i<forms.size();i++) {
            JsonNode form=forms.get(i);
            check(Set.of("MONSTER","ITEM","SPELL").contains(form.path("type").asText()),"type","Проверьте тип");
            check(form.path("tags").isArray() && form.path("tags").path(0).asText().equals("PDF"),"tags","Нужна метка PDF");
            UUID request=UUID.nameUUIDFromBytes((key+"/"+i).getBytes(StandardCharsets.UTF_8));
            boolean partial=false;
            try { validate(form); }
            catch(Invalid e) {
                if(!e.field.startsWith("details")) throw e;
                // Keep a source excerpt instead of inventing missing ability scores or spell parameters.
                var draft=(com.fasterxml.jackson.databind.node.ObjectNode)form.deepCopy();
                draft.putObject("details");
                draft.put("pdfDraft",true);
                form=draft;
                partial=true;
            }
            write("BOOK",null,"",request,form);
            items.add(db.queryForMap("SELECT result->>'id' AS id,(result->>'revision')::int AS revision,? AS partial FROM card_request WHERE request_id=?",partial,request));
        }
        return Map.of("items",items);
    }

    @PostMapping
    @Transactional
    public ResponseEntity<String> create(@RequestHeader("Idempotency-Key") UUID key,@RequestBody JsonNode form) {
        return write("POST",null,"",key,form);
    }

    @PutMapping("/{id}")
    @Transactional
    public ResponseEntity<String> edit(@PathVariable UUID id,@RequestHeader("If-Match") String tag,
            @RequestHeader("Idempotency-Key") UUID key,@RequestBody JsonNode form) {
        return write("PUT",id,tag,key,form);
    }

    @PatchMapping("/{id}")
    @Transactional
    public ResponseEntity<String> archive(@PathVariable UUID id,@RequestHeader("If-Match") String tag,
            @RequestHeader("Idempotency-Key") UUID key,@RequestBody JsonNode form) {
        return write("PATCH",id,tag,key,form);
    }

    private ResponseEntity<String> write(String method,UUID id,String tag,UUID key,JsonNode form) {
        String fingerprint;
        try {
            String request=method+"|"+id+"|"+tag+"|"+form;
            fingerprint=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(request.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {throw new IllegalStateException(e);}
        boolean fresh=db.update("INSERT INTO card_request(request_id,fingerprint) VALUES (?,?) ON CONFLICT DO NOTHING",
            key,fingerprint)==1;
        if (fresh) {
            UUID cardId=id==null?UUID.randomUUID():id;
            if (id==null) db.update("INSERT INTO card(id) VALUES (?)",cardId);
            else {
                var old=db.queryForList("""
                    SELECT version,archived,data->>'type' AS type FROM card JOIN card_revision USING(id,revision)
                    WHERE id=? FOR UPDATE OF card
                    """,id).stream().findFirst().orElseThrow(()->new ResponseStatusException(NOT_FOUND));
                if (!tag.equals("\""+old.get("version")+"\""))
                    throw new ResponseStatusException(PRECONDITION_FAILED,"Карточка уже изменена. Откройте последнюю версию.");
                if ("PATCH".equals(method)) {
                    keys(form,"","archived");
                    check(form.path("archived").isBoolean(),"archived","Укажите состояние архива");
                    db.update("UPDATE card SET archived=?,version=version+1 WHERE id=? AND archived<>?",
                        form.get("archived").asBoolean(),id,form.get("archived").asBoolean());
                } else {
                    if (Boolean.TRUE.equals(old.get("archived")))
                        throw new ResponseStatusException(CONFLICT,"Сначала восстановите карточку");
                    check(old.get("type").equals(form.path("type").asText()),"type","Тип нельзя изменить");
                    db.update("UPDATE card SET revision=revision+1,version=version+1 WHERE id=?",id);
                }
            }
            if (!"PATCH".equals(method)) {
                if(!"BOOK".equals(method)||!form.path("pdfDraft").asBoolean()) validate(form);
                if (form.has("origin")) {
                    var src=form.get("origin");
                    check(Boolean.TRUE.equals(db.queryForObject("""
                        SELECT EXISTS(SELECT FROM rule_revision WHERE id=? AND locale=? AND revision=? AND kind=?)
                        """,Boolean.class,src.get("id").asText(),src.get("locale").asText(),
                        src.get("revision").asInt(),form.get("type").asText())),"origin","Исходная редакция не найдена");
                }
                db.update("INSERT INTO card_revision(id,revision,data) SELECT id,revision,?::jsonb FROM card WHERE id=?",
                    form.toString(),cardId);
            }
            db.update("UPDATE card_request SET result=(SELECT to_jsonb(c) FROM card c WHERE c.id=?) WHERE request_id=?",cardId,key);
        }
        return db.query("""
            SELECT result::text,result->>'version',result->>'id' FROM card_request WHERE request_id=? AND fingerprint=?
            """,(rs,n)->{
                var response=ResponseEntity.status(id==null?CREATED:OK).contentType(MediaType.APPLICATION_JSON).eTag(rs.getString(2));
                if(id==null) response.header("Location","/api/v1/cards/"+rs.getString(3));
                return response.body(rs.getString(1));
            },key,fingerprint).stream().findFirst().orElseThrow(()->new ResponseStatusException(CONFLICT,"Ключ запроса уже использован"));
    }

    @ExceptionHandler(Invalid.class)
    ResponseEntity<?> invalid(Invalid e) {
        return ResponseEntity.unprocessableEntity().body(Map.of("field",e.field,"message",e.field+" — "+e.getMessage()));
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<?> failure(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("message",e.getMessage()));
    }
}
