package local.helper;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.Supplier;

import static local.helper.Game.*;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/v1")
class SessionApi {
    private final JdbcTemplate db;
    private final ObjectMapper json;

    private final Snapshots snapshots;
    private final TransactionTemplate tx;
    private final CampaignStore world;
    private final Adventure adventure;
    private final CampaignArchive archive;

    SessionApi(JdbcTemplate db, ObjectMapper json,Snapshots snapshots,TransactionTemplate tx,CampaignStore world,Adventure adventure,CampaignArchive archive) {
        this.archive=archive;
        this.adventure=adventure;
        this.world=world;
        this.db = db;
        this.json = json;
        this.snapshots=snapshots;
        this.tx=tx;
    }

    record CampaignForm(String name) {}
    record SessionForm(UUID campaignId,String title) {}
    record Result(UUID id,long version,String status,long seq,UUID noteId) {}
    record State(UUID id,long version,String status,long seq,Plan plan,Progress progress) {}
    record Edit(List<Page> pages,List<UUID> globalPins,List<UUID> confirmedPageRemovals,JsonNode cards) {}
    record Pin(UUID cardId,UUID pageId,int revision) {}

    @GetMapping("/campaigns/{campaign}/export")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public ResponseEntity<byte[]> export(@PathVariable UUID campaign) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
            .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=campaign-"+campaign+".json")
            .cacheControl(CacheControl.noStore()).body(archive.export(campaign));
    }

    @PostMapping("/campaigns/import")
    @Transactional
    public ResponseEntity<Result> restore(@RequestHeader("Idempotency-Key") UUID key,@RequestBody JsonNode bundle) {
        return write(key,List.of("import",bundle),CREATED,()->new Result(archive.restore(bundle),1,null,0,null));
    }

    record Book(String name,List<Chapter> chapters) {}
    record Subject(UUID id,String kind,String name,String description) {}
    record Illustration(String title,byte[] data) {}
    record Chapter(String title,List<String> pages,List<String> titles,List<List<Integer>> edges,
                   List<Subject> subjects,List<Illustration> images) {}

    @GetMapping("/campaigns/search")
    Map<String,?> search(@RequestParam String q,@RequestParam(defaultValue="0") int offset) {
        String term=required(q,120).strip();
        if(term.length()<2||offset<0)throw invalid("Уточните запрос");
        return Map.of("items",db.queryForList("""
            SELECT s.id,c.name AS campaign,s.title,p->>'title' AS scene,n AS page,
                   substring(body from greatest(1,strpos(lower(body),lower(?))-60) for 200) AS excerpt
            FROM game_session s JOIN campaign c ON c.id=s.campaign_id
            CROSS JOIN LATERAL jsonb_array_elements(s.plan->'pages') WITH ORDINALITY AS pages(p,n)
            CROSS JOIN LATERAL (SELECT regexp_replace(p->>'text',
                '\\[([^]]+)\\]\\((srd|world|card):[a-z0-9./_-]+\\)','\\1','g') AS body) plain
            WHERE c.owner_id=? AND (strpos(lower(body),lower(?))>0 OR strpos(lower(p->>'title'),lower(?))>0
               OR strpos(lower(s.title),lower(?))>0 OR strpos(lower(c.name),lower(?))>0)
            ORDER BY s.updated_at DESC,s.id,n LIMIT 31 OFFSET ?
            """,term,Access.user(),term,term,term,term,offset));
    }

    private Plan bookPlan(UUID campaign,Chapter chapter,String title) {
        int count=chapter.pages.size();
        if((chapter.titles!=null&&chapter.titles.size()!=count)||(chapter.edges!=null&&chapter.edges.size()!=count))
            throw invalid("Проверьте сцены главы");
        var pictures=new ArrayList<Picture>();
        if(chapter.images!=null){
            if(chapter.images.size()>10)throw invalid("До 10 иллюстраций на главу");
            for(var image:chapter.images){
                if(image==null||image.data==null)throw invalid("Пустая иллюстрация");
                UUID id=UUID.randomUUID();
                Media.put(db,campaign,id,image.data);
                pictures.add(new Picture(id,required(image.title,120),List.of()));
            }
        }
        var ids=new ArrayList<UUID>();
        for(int i=0;i<count;i++)ids.add(UUID.randomUUID());
        var pages=new ArrayList<Page>();
        for(int i=0;i<count;i++){
            String label=chapter.titles!=null?chapter.titles.get(i):
                count==1?title:title.substring(0,Math.min(110,title.length()))+" · "+(i+1);
            var links=new ArrayList<UUID>();
            if(chapter.edges!=null){
                var targets=chapter.edges.get(i);
                if(targets==null||targets.size()>count)throw invalid("Проверьте переходы");
                for(Integer target:targets){
                    if(target==null||target<0||target>=count||target==i)throw invalid("Неизвестная сцена");
                    links.add(ids.get(target));
                }
            }
            pages.add(new Page(ids.get(i),label,required(chapter.pages.get(i),30000),List.of(),links,List.of(),"",
                i==0?pictures:List.of(),List.of()));
        }
        var plan=new Plan(pages);
        plan.validate();
        return plan;
    }

    @PostMapping("/campaigns/book")
    @Transactional
    public ResponseEntity<Result> book(@RequestHeader("Idempotency-Key") UUID key,@RequestBody Book book) {
        return write(key,List.of("book",book),CREATED,()->{
            if(book.chapters==null||book.chapters.isEmpty()||book.chapters.size()>300)
                throw invalid("Выберите от 1 до 300 глав");
            UUID campaign=UUID.randomUUID();
            db.update("INSERT INTO campaign(id,name,owner_id) VALUES(?,?,?)",campaign,required(book.name,120).strip(),Access.user());
            int order=0;
            var seen=new HashSet<UUID>();
            for(var chapter:book.chapters) {
                if(chapter==null||chapter.pages==null||chapter.pages.isEmpty()||chapter.pages.size()>100)
                    throw invalid("Нужно от 1 до 100 страниц плана в главе");
                String title=required(chapter.title,120).strip();
                var plan=bookPlan(campaign,chapter,title);
                UUID id=UUID.randomUUID();
                String data=encode(plan);
                db.update("""
                    INSERT INTO game_session(id,campaign_id,title,plan,updated_at)
                    VALUES(?,?,?,?::jsonb,now()-?*interval '1 millisecond')
                    """,id,campaign,title,data,order++);
                if(chapter.subjects!=null)for(var subject:chapter.subjects){
                    if(subject==null||subject.id==null||!seen.add(subject.id)||seen.size()>500)
                        throw invalid("Допустимо до 500 разных объектов мира и квестов");
                    String label=required(subject.name,120).strip();
                    if("QUEST".equals(subject.kind)){
                        String note=optional(subject.description,2000);
                        String condition=note==null||note.isBlank()?label:note.substring(0,Math.min(note.length(),500));
                        var quest=new Adventure.Quest(title,label,List.of(new Adventure.Stage(label,condition,false)),note);
                        adventure.save(campaign,subject.id,null,new Adventure.Change(id,quest));
                    }else{
                        if(!"NPC".equals(subject.kind)&&!"PLACE".equals(subject.kind))throw invalid("Тип объекта мира");
                        world.saveObject(campaign,subject.id,null,new CampaignStore.ObjectForm(subject.kind,label,subject.description,List.of()));
                    }
                }
                snapshots.collect(id,data);
            }
            return new Result(campaign,1,null,0,null);
        });
    }

    @PostMapping("/sessions/{id}/prepare")
    Map<String,?> prepare(@PathVariable UUID id) {
        state(id,false);
        db.update("UPDATE session_reference SET retry_at=now() WHERE session_id=? AND data IS NULL AND retry_at>now()+interval '10 seconds'",id);
        return db.queryForMap("""
            SELECT count(*) AS total,count(data) AS ready FROM session_reference WHERE session_id=?
            """,id);
    }

    @GetMapping("/campaigns")
    Map<String,?> campaigns() {
        return Map.of("items",db.queryForList("SELECT id,name FROM campaign WHERE owner_id=? ORDER BY created_at DESC",Access.user()));
    }

    @PostMapping("/campaigns")
    @Transactional
    public ResponseEntity<Result> createCampaign(@RequestHeader("Idempotency-Key") UUID key,
                                                  @RequestBody CampaignForm form) {
        return write(key,List.of("campaign",form),CREATED,() -> {
            UUID id = UUID.randomUUID();
            db.update("INSERT INTO campaign(id,name,owner_id) VALUES (?,?,?)",id,required(form.name,120).strip(),Access.user());
            return new Result(id,1,null,0,null);
        });
    }

    @GetMapping("/campaigns/{campaign}/quests")
    Map<String,?> quests(@PathVariable UUID campaign) {
        return Map.of("items",adventure.quests(campaign,null,null));
    }

    @GetMapping("/campaigns/{campaign}/quests/{id}/revisions")
    Map<String,?> revisions(@PathVariable UUID campaign,@PathVariable UUID id) {
        return Map.of("items",adventure.quests(campaign,id,null));
    }

    @PostMapping("/campaigns/{campaign}/quests")
    @Transactional
    public ResponseEntity<Result> createQuest(@PathVariable UUID campaign,@RequestHeader("Idempotency-Key") UUID key,
                                              @RequestBody Adventure.Change form) {
        return write(key,List.of("quest",campaign,form),CREATED,()->{
            UUID id=UUID.randomUUID();
            return new Result(id,adventure.save(campaign,id,null,form),null,0,null);
        });
    }

    @PutMapping("/campaigns/{campaign}/quests/{id}")
    @Transactional
    public ResponseEntity<Result> saveQuest(@PathVariable UUID campaign,@PathVariable UUID id,
            @RequestHeader("Idempotency-Key") UUID key,@RequestHeader("If-Match") String tag,
            @RequestBody Adventure.Change form) {
        return write(key,List.of("quest",campaign,id,tag,form),OK,()->
            new Result(id,adventure.save(campaign,id,tag,form),null,0,null));
    }

    @GetMapping("/sessions/{id}/recap")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String,?> recap(@PathVariable UUID id) {
        if(db.queryForList("SELECT id FROM game_session WHERE id=?",UUID.class,id).isEmpty())
            throw new ResponseStatusException(NOT_FOUND,"Игра не найдена");
        return Collections.singletonMap("previous",adventure.recap(id).orElse(null));
    }

    @GetMapping("/campaigns/{campaign}/objects")
    Map<String,?> objects(@PathVariable UUID campaign) {
        return Map.of("items",world.objects(campaign,null,null));
    }

    @GetMapping("/campaigns/{campaign}/objects/{id}/revisions/{version}")
    JsonNode object(@PathVariable UUID campaign,@PathVariable UUID id,@PathVariable long version) {
        return world.objects(campaign,id,version).stream().findFirst()
            .orElseThrow(()->new ResponseStatusException(NOT_FOUND,"Редакция не найдена"));
    }

    @PostMapping("/campaigns/{campaign}/objects")
    @Transactional
    public ResponseEntity<Result> createObject(@PathVariable UUID campaign,@RequestHeader("Idempotency-Key") UUID key,
                                                @RequestBody CampaignStore.ObjectForm form) {
        return write(key,List.of("world",campaign,form),CREATED,()->{
            UUID id=UUID.randomUUID();
            return new Result(id,world.saveObject(campaign,id,null,form),null,0,null);
        });
    }

    @PutMapping("/campaigns/{campaign}/objects/{id}")
    @Transactional
    public ResponseEntity<Result> updateObject(@PathVariable UUID campaign,@PathVariable UUID id,
            @RequestHeader("Idempotency-Key") UUID key,@RequestHeader("If-Match") String tag,
            @RequestBody CampaignStore.ObjectForm form) {
        return write(key,List.of("world",campaign,id,tag,form),OK,()->
            new Result(id,world.saveObject(campaign,id,tag,form),null,0,null));
    }

    @GetMapping("/campaigns/{campaign}/events")
    Map<String,?> events(@PathVariable UUID campaign,@RequestParam(defaultValue="0") int cursor) {
        if(cursor<0) throw invalid("Неверная позиция");
        var rows=world.events(campaign,cursor);
        return Map.of("items",rows.subList(0,Math.min(rows.size(),50)),"more",rows.size()>50);
    }

    @GetMapping("/campaigns/{campaign}/templates")
    Map<String,?> templates(@PathVariable UUID campaign) {
        return Map.of("items",world.templates(campaign));
    }

    @PostMapping("/campaigns/{campaign}/drafts")
    @Transactional
    public ResponseEntity<Result> draft(@PathVariable UUID campaign,@RequestHeader("Idempotency-Key") UUID key,
                                         @RequestBody CampaignStore.Draft form) {
        return write(key,List.of("draft",campaign,form),CREATED,()->
            new Result(world.draft(campaign,form),1,"DRAFT",0,null));
    }

    @PostMapping("/sessions/{id}/templates")
    @Transactional
    public ResponseEntity<Result> template(@PathVariable UUID id,@RequestHeader("If-Match") String tag,
            @RequestHeader("Idempotency-Key") UUID key,@RequestBody CampaignStore.Template form) {
        return write(key,List.of("template",id,tag,form),CREATED,()->{
            var current=state(id,true);
            if(!tag.equals("\""+current.version+"\"")) throw new ResponseStatusException(PRECONDITION_FAILED,"Перечитайте план");
            return new Result(world.template(id,form),1,null,0,null);
        });
    }

    @PostMapping("/sessions/{id}/scenes")
    @Transactional
    public ResponseEntity<Result> append(@PathVariable UUID id,@RequestHeader("If-Match") String tag,
            @RequestHeader("Idempotency-Key") UUID key,@RequestBody CampaignStore.Scene form) {
        return write(key,List.of("scene",id,tag,form),OK,()->{
            State s=lock(id,tag,"DRAFT");
            world.append(id,s.plan,form.templateId());
            return new Result(id,s.version+1,s.status,0,null);
        });
    }

    @GetMapping("/sessions")
    Map<String,?> sessions(@RequestParam(required=false) String status) {
        return Map.of("items",db.queryForList("""
            SELECT id,campaign_id AS "campaignId",title,status,version,updated_at AS "updatedAt",summary
            FROM game_session WHERE owner_id=? AND (?::text IS NULL OR status=?) ORDER BY updated_at DESC,id DESC
            """,Access.user(),status,status));
    }

    @PostMapping("/sessions")
    @Transactional
    public ResponseEntity<Result> createSession(@RequestHeader("Idempotency-Key") UUID key,
                                                 @RequestBody SessionForm form) {
        return write(key,List.of("session",form),CREATED,() -> {
            if (!Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM campaign WHERE id=? AND owner_id=?)",
                    Boolean.class,form.campaignId,Access.user()))) throw invalid("Выберите кампанию");
            UUID id = UUID.randomUUID();
            Plan plan = new Plan(List.of(new Page(UUID.randomUUID(),"План","",List.of())));
            db.update("INSERT INTO game_session(id,campaign_id,title,plan) VALUES (?,?,?,?::jsonb)",
                id,form.campaignId,required(form.title,120).strip(),encode(plan));
            return new Result(id,1,"DRAFT",0,null);
        });
    }

    @GetMapping("/sessions/{id}")
    ResponseEntity<?> detail(@PathVariable UUID id) {
        var rows = db.query("""
            SELECT id,campaign_id,title,status,version,progress,summary,last_seq FROM game_session WHERE id=?
            """,(rs,n) -> {
                var row = new LinkedHashMap<String,Object>();
                row.put("id",id);
                row.put("campaignId",rs.getObject("campaign_id"));
                row.put("title",rs.getString("title"));
                row.put("status",rs.getString("status"));
                row.put("version",rs.getLong("version"));
                row.put("lastSeq",rs.getLong("last_seq"));
                row.put("progress",decode(rs.getString("progress"),Progress.class));
                row.put("summary",rs.getString("summary"));
                return row;
            },id);
        var row = one(rows);
        return ResponseEntity.ok().eTag(row.get("version").toString()).body(row);
    }

    @GetMapping("/sessions/{id}/plan")
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public ResponseEntity<?> plan(@PathVariable UUID id) {
        State state = state(id,false);
        ObjectNode plan=json.valueToTree(state.plan);
        var cards=plan.putArray("cards");
        snapshots.copies(id).forEach(value->cards.add(decode(value,JsonNode.class)));
        return ResponseEntity.ok().eTag(""+state.version).body(Map.of("schemaVersion",2,"plan",plan));
    }

    @PutMapping("/sessions/{id}/plan")
    @Transactional
    public ResponseEntity<Result> update(@PathVariable UUID id,@RequestHeader("If-Match") String tag,
                                          @RequestHeader("Idempotency-Key") UUID key,@RequestBody Edit edit) {
        return write(key,List.of("plan",id,tag,edit),OK,() -> {
            State s = lock(id,tag,"DRAFT");
            if(edit.cards!=null) throw invalid("Копии карточек изменяет только сервис сессий");
            Plan plan=new Plan(edit.pages,edit.globalPins);
            plan.validate();
            var remaining=plan.pages().stream().map(Page::id).toList();
            for(Page page:s.plan.pages()) for(UUID target:page.links())
                if(!remaining.contains(target) && (edit.confirmedPageRemovals==null || !edit.confirmedPageRemovals.contains(target)))
                    throw invalid("Подтвердите удаление страницы с переходами");
            snapshots.save(id,plan,encode(plan));
            return new Result(id,s.version+1,s.status,0,null);
        });
    }

    @PostMapping("/sessions/{id}/pins")
    ResponseEntity<Result> pin(@PathVariable UUID id,@RequestHeader("If-Match") String tag,
            @RequestHeader("Idempotency-Key") UUID key,@RequestBody Pin pin) {
        return attach(id,tag,key,pin,false);
    }

    @PostMapping("/sessions/{id}/pins/{cardId}/refresh")
    ResponseEntity<Result> refresh(@PathVariable UUID id,@PathVariable UUID cardId,@RequestHeader("If-Match") String tag,
            @RequestHeader("Idempotency-Key") UUID key,@RequestBody Pin pin) {
        return attach(id,tag,key,new Pin(cardId,null,pin.revision),true);
    }

    private ResponseEntity<Result> attach(UUID id,String tag,UUID key,Pin pin,boolean refresh) {
        if(pin.cardId==null||pin.revision<1) throw invalid("Укажите карточку и её редакцию");
        var input=List.of(refresh?"refresh":"pin",id,tag,pin);
        var previous=replay(key,fingerprint(input),OK);
        if(previous!=null) return previous;
        State before=state(id,false);
        boolean exists=before.plan.pinned().contains(pin.cardId);
        if(!"DRAFT".equals(before.status)) throw new ResponseStatusException(CONFLICT,"План зафиксирован");
        if(refresh&&!exists) throw invalid("Карточка не закреплена");
        if(!refresh && pin.pageId!=null) before.plan.page(pin.pageId);
        // Fetch outside the transaction. Re-check the version under the session lock.
        var copy=refresh||!exists?snapshots.fetch(pin.cardId,pin.revision):null;
        return tx.execute(status->write(key,input,OK,()->{
            State s=lock(id,tag,"DRAFT");
            Plan plan=refresh?s.plan:s.plan.addPin(pin.pageId,pin.cardId);
            if(copy!=null) snapshots.put(id,pin.cardId,copy);
            snapshots.save(id,plan,encode(plan));
            return new Result(id,s.version+1,s.status,0,null);
        }));
    }

    @PostMapping("/sessions/{id}/commands")
    @Transactional
    public ResponseEntity<Result> command(@PathVariable UUID id,@RequestHeader("If-Match") String tag,
                                           @RequestHeader("Idempotency-Key") UUID key,@RequestBody Command c) {
        return write(key,List.of("command",id,tag,c),OK,() -> {
            State s = lock(id,tag,"START".equals(c.type()) ? "DRAFT" : "ACTIVE");
            Progress progress = s.progress == null ? new Progress() : s.progress;
            if("SET_MASTER_NOTE".equals(c.type())) {
                s.plan.page(c.pageId());
                String value=optional(c.text(),8000).strip();
                if(value.equals(progress.masterNotes.getOrDefault(c.pageId(),"")))
                    return new Result(id,s.version,s.status,s.seq,null);
                if(value.isEmpty()) progress.masterNotes.remove(c.pageId());
                else progress.masterNotes.put(c.pageId(),value);
                // Private annotations never enter the journal, recap or history index.
                db.update("UPDATE game_session SET progress=?::jsonb,version=version+1,updated_at=now() WHERE id=?",
                    encode(progress),id);
                return new Result(id,s.version+1,s.status,s.seq,null);
            }
            Event event = "EDIT_NOTE".equals(c.type())?editNote(id,c):progress.apply(s.plan,c);
            if (event == null) return new Result(id,s.version,s.status,s.seq,null);
            String status = event.type().equals("FINISHED") ? "FINISHED" : "ACTIVE";
            try {
                db.update("""
                    UPDATE game_session SET progress=?::jsonb,status=?,summary=?,last_seq=last_seq+1,
                    version=version+1,updated_at=now() WHERE id=?
                    """,encode(progress),status,event.payload().getOrDefault("summary",""),id);
            } catch (DuplicateKeyException ex) {
                throw new ResponseStatusException(CONFLICT,"Сначала завершите активную игру");
            }
            db.update("""
                INSERT INTO journal_entry(session_id,seq,page_id,type,payload) VALUES (?,?,?,?,?::jsonb)
                """,id,s.seq+1,event.pageId(),event.type(),encode(event.payload()));
            if(event.payload().containsKey("text")) snapshots.collect(id,encode(event.payload()));
            if ("FINISHED".equals(status)) {
                db.update("""
                    UPDATE campaign SET battle=NULL,party_version=party_version+1
                    WHERE id=(SELECT campaign_id FROM game_session WHERE id=?) AND battle IS NOT NULL
                    """,id);
                db.update("""
                    INSERT INTO finished_outbox(session_id,source_version,finished_at,campaign_name)
                    SELECT s.id,s.version,s.updated_at,c.name FROM game_session s
                    JOIN campaign c ON c.id=s.campaign_id WHERE s.id=?
                    """,id);
            }
            return new Result(id,s.version+1,status,s.seq+1,(UUID)event.payload().get("noteId"));
        });
    }

    private Event editNote(UUID session,Command command) {
        if(command.noteId()==null) throw invalid("Не указана заметка");
        String text=required(command.text(),8000).strip();
        var previous=db.queryForList("""
            SELECT page_id,payload->>'text' AS text FROM journal_entry
            WHERE session_id=? AND type IN ('NOTE_ADDED','NOTE_EDITED') AND payload->>'noteId'=?
            ORDER BY seq DESC LIMIT 1
            """,session,command.noteId().toString());
        if(previous.isEmpty()) throw invalid("Заметка этой игры не найдена");
        var row=previous.getFirst();
        if(text.equals(row.get("text"))) return null;
        return new Event("NOTE_EDITED",(UUID)row.get("page_id"),Map.of("noteId",command.noteId(),"text",text));
    }

    @GetMapping("/sessions/{id}/notes/{noteId}/revisions")
    Map<String,?> revisions(@PathVariable UUID id,@PathVariable UUID noteId,
                             @RequestParam(defaultValue="0") long cursor) {
        var rows=db.queryForList("""
            SELECT seq,at,page_id AS "pageId",payload->>'text' AS text FROM journal_entry
            WHERE session_id=? AND type IN ('NOTE_ADDED','NOTE_EDITED') AND payload->>'noteId'=? AND seq>?
            ORDER BY seq LIMIT 101
            """,id,noteId.toString(),cursor);
        if(rows.isEmpty() && cursor==0) throw new ResponseStatusException(NOT_FOUND,"Заметка не найдена");
        var result=new LinkedHashMap<String,Object>();
        result.put("items",rows.subList(0,Math.min(100,rows.size())));
        result.put("nextCursor",rows.size()>100?rows.get(99).get("seq"):null);
        return result;
    }

    @GetMapping(value="/sessions/{id}/references",produces=MediaType.APPLICATION_JSON_VALUE)
    String reference(@PathVariable UUID id,@RequestParam String target) {
        return db.queryForList("""
            SELECT data::text FROM session_reference WHERE session_id=? AND target=? AND data IS NOT NULL
            """,String.class,id,target).stream().findFirst()
            .orElseThrow(()->new ResponseStatusException(NOT_FOUND,"Копии нет в сессии"));
    }

    @GetMapping("/sessions/{id}/journal")
    Map<String,?> journal(@PathVariable UUID id,@RequestParam(required=false) Long beforeSeq,
                          @RequestParam(defaultValue="false") boolean compact,
                          @RequestParam(required=false) UUID pageId) {
        long before = beforeSeq == null ? Long.MAX_VALUE : beforeSeq;
        var rows = db.query("""
            SELECT e.seq,e.at,e.page_id,e.type,coalesce(latest.payload,e.payload) AS payload,
                   coalesce(latest.seq,e.seq) AS latest_seq
            FROM journal_entry e
            LEFT JOIN LATERAL (
              SELECT j.payload,j.seq FROM journal_entry j
              WHERE ? AND e.type='NOTE_ADDED' AND j.session_id=e.session_id
                AND j.type IN ('NOTE_ADDED','NOTE_EDITED') AND j.payload->>'noteId'=e.payload->>'noteId'
              ORDER BY j.seq DESC LIMIT 1
            ) latest ON true
            WHERE e.session_id=? AND e.seq<? AND (NOT ? OR e.type<>'NOTE_EDITED')
              AND (?::uuid IS NULL OR e.page_id=?)
            ORDER BY e.seq DESC LIMIT 101
            """,(rs,n) -> {
                var row = new LinkedHashMap<String,Object>();
                row.put("seq",rs.getLong("seq"));
                row.put("latestSeq",rs.getLong("latest_seq"));
                row.put("at",rs.getTimestamp("at").toInstant());
                row.put("pageId",rs.getObject("page_id"));
                row.put("type",rs.getString("type"));
                row.put("payload",decode(rs.getString("payload"),Map.class));
                return row;
            },compact,id,before,compact,pageId,pageId);
        return Map.of("items",rows.subList(0,Math.min(rows.size(),100)).reversed(),"hasEarlier",rows.size()>100);
    }

    private State state(UUID id,boolean lock) {
        return one(db.query("SELECT version,status,last_seq,plan,progress FROM game_session WHERE id=?"
                + (lock ? " FOR UPDATE" : ""),
            (rs,n) -> new State(id,rs.getLong("version"),rs.getString("status"),rs.getLong("last_seq"),
                decode(rs.getString("plan"),Plan.class),decode(rs.getString("progress"),Progress.class)),id));
    }

    private State lock(UUID id,String tag,String expected) {
        State state = state(id,true);
        if (!tag.equals("\"" + state.version + "\""))
            throw new ResponseStatusException(PRECONDITION_FAILED,"Игра изменена в другой вкладке. Обновите страницу.");
        if (!state.status.equals(expected)) throw new ResponseStatusException(CONFLICT,"Действие недоступно");
        return state;
    }

    private static <T> T one(List<T> values) {
        if (values.isEmpty()) throw new ResponseStatusException(NOT_FOUND,"Игра не найдена");
        return values.getFirst();
    }

    private String fingerprint(Object input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(encode(input).getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private ResponseEntity<Result> replay(UUID key,String fingerprint,HttpStatus code) {
        var rows=db.queryForList("SELECT fingerprint,response::text AS result FROM request_result WHERE key=? AND owner_id=?",key,Access.user());
        if(rows.isEmpty()) return null;
        var row=rows.getFirst();
        if(!fingerprint.equals(row.get("fingerprint"))) throw new ResponseStatusException(CONFLICT,"Ключ повтора уже использован");
        Result result=decode((String)row.get("result"),Result.class);
        return ResponseEntity.status(code).eTag(""+result.version).body(result);
    }

    private ResponseEntity<Result> write(UUID key,Object input,HttpStatus code,Supplier<Result> action) {
        String fingerprint=fingerprint(input);
        Result result;
        if (db.update("INSERT INTO request_result(key,fingerprint,owner_id) VALUES (?,?,?) ON CONFLICT DO NOTHING",
                key,fingerprint,Access.user()) == 1) {
            result = action.get();
            db.update("UPDATE request_result SET response=?::jsonb WHERE key=? AND owner_id=?",encode(result),key,Access.user());
        } else {
            return replay(key,fingerprint,code);
        }
        return ResponseEntity.status(code).eTag(""+result.version).body(result);
    }

    private String encode(Object value) {
        try { return json.writeValueAsString(value); }
        catch (JsonProcessingException ex) { throw new IllegalStateException(ex); }
    }

    private <T> T decode(String value,Class<T> type) {
        if (value == null) return null;
        try { return json.readValue(value,type); }
        catch (JsonProcessingException ex) { throw new IllegalStateException(ex); }
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<?> error(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("message",String.valueOf(e.getReason())));
    }
}
