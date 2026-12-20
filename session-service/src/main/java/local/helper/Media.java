package local.helper;

import java.io.*;
import java.util.*;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static local.helper.Game.*;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/v1/campaigns/{campaign}/images")
class Media {
    private final JdbcTemplate db;
    Media(JdbcTemplate db) {this.db=db;}

    static void check(JdbcTemplate db,UUID campaign,Plan plan) {
        var images=new HashSet<>(db.queryForList("SELECT id FROM campaign_image WHERE campaign_id=?",UUID.class,campaign));
        var objects=new HashSet<>(db.queryForList("SELECT DISTINCT id FROM world_revision WHERE campaign_id=?",UUID.class,campaign));
        for(Page p:plan.pages()) for(var picture:p.pictures()) {
            if(!images.contains(picture.imageId())) throw invalid("Изображение не найдено в кампании");
            for(var marker:picture.markers())
                if(marker.objectId()!=null&&!objects.contains(marker.objectId())) throw invalid("Не найден объект маркера");
        }
    }

    static void put(JdbcTemplate db,UUID campaign,UUID id,byte[] bytes) {
        if(bytes==null||bytes.length==0||bytes.length>4194304) throw invalid("Изображение должно быть до 4 МиБ");
        String mime;
        try(var stream=new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers=ImageIO.getImageReaders(stream);
            if(!readers.hasNext()) throw invalid("Нужна карта PNG или JPEG");
            var reader=readers.next();
            try {
                mime=switch(reader.getFormatName().toLowerCase(Locale.ROOT)) {
                    case "png" -> "image/png";
                    case "jpeg" -> "image/jpeg";
                    default -> throw invalid("Нужна карта PNG или JPEG");
                };
                reader.setInput(stream,true,true);
                if((long)reader.getWidth(0)*reader.getHeight(0)>20000000)
                    throw invalid("Размер карты больше 20 мегапикселей");
                reader.read(0).flush();
            } finally {reader.dispose();}
        } catch(IOException|IllegalArgumentException e) {throw invalid("Повреждённое изображение");}
        db.update("INSERT INTO campaign_image(campaign_id,id,mime,content) VALUES(?,?,?,?)",campaign,id,mime,bytes);
    }

    @PostMapping(consumes={"image/png","image/jpeg"})
    @ResponseStatus(CREATED)
    Map<String,UUID> upload(@PathVariable UUID campaign,@RequestBody byte[] body) {
        if(db.queryForList("SELECT id FROM campaign WHERE id=?",UUID.class,campaign).isEmpty())
            throw new ResponseStatusException(NOT_FOUND);
        UUID id=UUID.randomUUID();
        put(db,campaign,id,body);
        return Map.of("id",id);
    }

    @GetMapping("/{id}")
    ResponseEntity<byte[]> get(@PathVariable UUID campaign,@PathVariable UUID id) {
        return db.query("SELECT mime,content FROM campaign_image WHERE campaign_id=? AND id=?",
            (rs,n)->ResponseEntity.ok().contentType(MediaType.parseMediaType(rs.getString(1)))
                .header("X-Content-Type-Options","nosniff").body(rs.getBytes(2)),campaign,id)
            .stream().findFirst().orElseThrow(()->new ResponseStatusException(NOT_FOUND));
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<?> error(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("message",String.valueOf(e.getReason())));
    }
}
