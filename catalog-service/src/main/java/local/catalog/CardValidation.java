package local.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import java.nio.charset.StandardCharsets;

final class CardValidation {
    private CardValidation() {}

    static class Invalid extends RuntimeException {
        final String field;
        Invalid(String field, String message) {
            super(message);
            this.field=field;
        }
    }

    static void check(boolean ok,String field,String reason) {
        if (!ok) throw new Invalid(field,reason);
    }

    static void keys(JsonNode obj,String path,String allowed) {
        check(obj.isObject(),path,"Нужен объект");
        var names=Arrays.asList(allowed.split(" "));
        obj.fieldNames().forEachRemaining(k -> check(names.contains(k),path+k,"Неизвестное поле"));
    }

    private static String string(JsonNode value,String path,int max,boolean required) {
        check(value.isTextual() && (!required || !value.asText().isBlank()),path,"Введите текст");
        check(value.asText().length()<=max && value.asText().indexOf(0)<0,path,"Проверьте текст, максимум "+max+" символов");
        return value.asText().strip();
    }

    private static void integer(JsonNode value,String path,int min,int max) {
        check(value.isIntegralNumber() && value.canConvertToInt() && value.intValue()>=min && value.intValue()<=max,
            path,"Введите целое число от "+min+" до "+max);
    }

    private static void list(JsonNode obj,String key,boolean required) {
        if (!required && !obj.has(key)) return;
        String path="details."+key;
        JsonNode items=obj.path(key);
        check(items.isArray(),path,"Нужен список");
        for (int i=0;i<items.size();i++) {
            String prefix=path+"["+i+"].";
            JsonNode item=items.get(i);
            keys(item,prefix,"name text");
            string(item.path("name"),prefix+"name",120,true);
            string(item.path("text"),prefix+"text",8000,true);
        }
    }

    private static void fields(JsonNode d,String required,String optional) {
        for (String k:required.split(" ")) string(d.path(k),"details."+k,300,true);
        for (String k:optional.split(" ")) if (d.has(k)) string(d.get(k),"details."+k,300,false);
    }

    static void validate(JsonNode data) {
        keys(data,"","name type description tags customFields details origin");
        check(data.toString().getBytes(StandardCharsets.UTF_8).length<=65536,"name","Карточка превышает 64 КиБ");
        String type=data.path("type").asText();
        string(data.path("name"),"name",120,true);
        string(data.path("description"),"description",8000,Set.of("SPELL","ABILITY").contains(type));
        JsonNode tags=data.path("tags"), extras=data.path("customFields");
        check(tags.isArray() && tags.size()<=20,"tags","Допустимо до 20 тегов");
        Set<String> used=new HashSet<>();
        for (JsonNode t:tags)
            check(used.add(string(t,"tags",40,true).toLowerCase(Locale.ROOT)),"tags","Теги должны быть уникальными");
        check(extras.isArray() && extras.size()<=30,"customFields","Допустимо до 30 дополнительных полей");
        used.clear();
        for (int i=0;i<extras.size();i++) {
            var e=extras.get(i);
            String path="customFields["+i+"].";
            keys(e,path,"label type value");
            String label=string(e.path("label"),path+"label",60,true);
            check(used.add(label.toLowerCase(Locale.ROOT)),path+"label","Повтор подписи");
            var value=e.path("value");
            switch(e.path("type").asText()) {
                case "NUMBER" -> check(value.isNumber() && Double.isFinite(value.asDouble()),path+"value","Введите число");
                case "BOOLEAN" -> check(value.isBoolean(),path+"value","Выберите да или нет");
                case "TEXT" -> string(value,path+"value",8000,false);
                default -> throw new Invalid(path+"type","Неизвестный тип");
            }
        }
        if (data.has("origin")) {
            JsonNode origin=data.get("origin");
            keys(origin,"origin.","id locale revision");
            string(origin.path("id"),"origin.id",180,true);
            string(origin.path("locale"),"origin.locale",2,true);
            integer(origin.path("revision"),"origin.revision",1,Integer.MAX_VALUE);
        }
        JsonNode d=data.path("details");
        switch(type) {
            case "MONSTER" -> {
                String optional="alignment source hitDice resistances immunities vulnerabilities skills saves senses languages";
                keys(d,"details.","size creatureType cr ac hp speed stats actions traits reactions bonusActions legendaryActions "+optional);
                fields(d,"size creatureType speed",optional);
                check(d.path("cr").isTextual() && d.path("cr").asText().matches("0|1/[248]|[1-9]|[12][0-9]|30"),
                    "details.cr","Проверьте показатель опасности");
                integer(d.path("ac"),"details.ac",0,99);
                integer(d.path("hp"),"details.hp",1,99999);
                keys(d.path("stats"),"details.stats.","str dex con int wis cha");
                for (String stat:List.of("str","dex","con","int","wis","cha"))
                    integer(d.path("stats").path(stat),"details.stats."+stat,1,30);
                list(d,"actions",true);
                for (String k:List.of("traits","reactions","bonusActions","legendaryActions")) list(d,k,false);
            }
            case "ITEM" -> {
                keys(d,"details.","category rarity attunement attunementRequirement effects weightLb price properties charges");
                fields(d,"category rarity","price attunementRequirement");
                if (d.has("properties")) string(d.get("properties"),"details.properties",8000,false);
                check(d.path("attunement").isBoolean(),"details.attunement","Укажите настройку");
                check(d.path("attunement").asBoolean() || d.path("attunementRequirement").asText().isBlank(),
                    "details.attunementRequirement","Включите настройку или удалите условие");
                if (d.has("weightLb")) check(d.get("weightLb").isNumber() && d.get("weightLb").asDouble()>=0
                    && Double.isFinite(d.get("weightLb").asDouble()),"details.weightLb","Проверьте вес");
                if (d.has("charges")) {
                    var c=d.get("charges");
                    keys(c,"details.charges.","max recovery");
                    integer(c.path("max"),"details.charges.max",1,9999);
                    string(c.path("recovery"),"details.charges.recovery",300,true);
                }
                list(d,"effects",true);
            }
            case "SPELL" -> {
                keys(d,"details.","level school castingTime range components duration concentration ritual");
                fields(d,"school castingTime range components duration","");
                integer(d.path("level"),"details.level",0,9);
                for (String k:List.of("concentration","ritual"))
                    check(d.path(k).isBoolean(),"details."+k,"Выберите да или нет");
            }
            case "ABILITY" -> {
                keys(d,"details.","activation source limits recovery");
                fields(d,"activation","source limits recovery");
            }
            default -> throw new Invalid("type","Неизвестный тип карточки");
        }
    }
}
