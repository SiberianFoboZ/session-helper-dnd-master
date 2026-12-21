package local.helper;

import java.util.*;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.*;

class Game {
    record Item(UUID id, String text) {}
    record Marker(Double x,Double y,String label,String note,UUID objectId,String color) {}
    private static final Set<String> MARKER_COLORS=Set.of("red","green","blue","purple","orange");
    record Picture(UUID imageId,String title,List<Marker> markers) {}
    record Enemy(String name,Integer count,Integer ac,Integer hp,Integer bonus,String source) {
        void validate() {
            required(name,110);
            optional(source,600);
            if(count==null || count<1 || count>50 || ac==null || ac<0 || ac>99 ||
               hp==null || hp<1 || hp>9999 || bonus==null || bonus< -30 || bonus>99)
                throw invalid("Проверьте параметры противников");
        }
    }
    record Page(UUID id, String title, String text, List<Item> items,List<UUID> links,List<UUID> pins,
                String secret,List<Picture> pictures,List<Enemy> enemies) {
        Page(UUID id,String title,String text,List<Item> items,List<UUID> links,List<UUID> pins) {
            this(id,title,text,items,links,pins,"",List.of(),List.of());
        }
        Page(UUID id,String title,String text,List<Item> items) {
            this(id,title,text,items,List.of(),List.of());
        }
        Page {
            secret=secret==null?"":secret;
            pictures=pictures==null?List.of():pictures;
            enemies=enemies==null?List.of():enemies;
            text=text==null?"":text;
            links=links==null?List.of():links;
            pins=pins==null?List.of():pins;
        }
    }
    record Plan(List<Page> pages,List<UUID> globalPins) {
        Plan(List<Page> pages) { this(pages,List.of()); }
        Plan { globalPins=globalPins==null?List.of():globalPins; }

        Set<UUID> pinned() {
            var ids=new HashSet<>(globalPins);
            for (Page p:pages) ids.addAll(p.pins);
            return ids;
        }

        Plan addPin(UUID scope,UUID card) {
            var pins=new ArrayList<>(scope==null?globalPins:page(scope).pins);
            if (pins.contains(card)) throw new ResponseStatusException(CONFLICT,"Карточка уже закреплена здесь");
            pins.add(card);
            if (scope==null) return new Plan(pages,pins);
            return new Plan(pages.stream().map(p->p.id.equals(scope)?
                new Page(p.id,p.title,p.text,p.items,p.links,pins,p.secret,p.pictures,p.enemies):p).toList(),globalPins);
        }

        private static void distinct(List<UUID> values) {
            if (values.stream().anyMatch(Objects::isNull) || new HashSet<>(values).size()!=values.size())
                throw invalid("Пустая или повторная ссылка");
        }
        void validate() {
            if (pages == null || pages.isEmpty() || pages.size() > 100)
                throw invalid("План должен содержать от 1 до 100 страниц");
            Set<UUID> ids = new HashSet<>();
            distinct(globalPins);
            for (Page p : pages) {
                if (p == null || p.id == null || !ids.add(p.id) || p.items == null || p.items.size() > 100)
                    throw invalid("Проверьте страницы и количество пунктов");
                required(p.title,120);
                optional(p.text,30000);
                optional(p.secret,8000);
                int opponents=0;
                for(Enemy enemy:p.enemies) {
                    if(enemy==null) throw invalid("Проверьте состав боя");
                    enemy.validate();
                    opponents+=enemy.count;
                    if(opponents>50) throw invalid("До 50 противников на сцену");
                }
                if(p.pictures.size()>10) throw invalid("До 10 изображений на сцену");
                for(Picture picture:p.pictures) {
                    if(picture==null || picture.imageId==null || picture.markers==null || picture.markers.size()>100)
                        throw invalid("Проверьте изображение и маркеры");
                    required(picture.title,120);
                    for(Marker m:picture.markers) {
                        if(m==null || m.x==null || m.y==null || !(m.x>=0 && m.x<=1 && m.y>=0 && m.y<=1))
                            throw invalid("Маркер вне карты");
                        required(m.label,120);
                        if(m.color!=null && !MARKER_COLORS.contains(m.color))
                            throw invalid("Неизвестный цвет маркера");
                        optional(m.note,2000);
                    }
                }
                distinct(p.pins);
                distinct(p.links);
                for (Item item : p.items) {
                    if (item == null || item.id == null || !ids.add(item.id))
                        throw invalid("Повтор идентификатора пункта");
                    required(item.text,300);
                }
            }
            if (pinned().size()>200) throw invalid("Допустимо до 200 разных карточек");
            for (Page p:pages) for (UUID target:p.links) {
                if (p.id.equals(target)) throw invalid("Переход на ту же страницу");
                page(target);
            }
        }

        Page page(UUID id) {
            return pages.stream().filter(p -> p.id.equals(id)).findFirst()
                .orElseThrow(() -> invalid("Страница не найдена"));
        }
    }

    record Command(String type, UUID pageId, String mode, UUID itemId, Boolean checked,
                   String status, String text, String summary, boolean confirmed, boolean confirmOpenItems, UUID noteId) {}
    record Event(String type, UUID pageId, Map<String,Object> payload) {}

    static class Progress {
        public UUID currentPageId;
        public List<UUID> backStack = new ArrayList<>();
        public Map<UUID,String> pageStates = new HashMap<>();
        public Map<UUID,String> masterNotes = new HashMap<>();
        public Set<UUID> checkedItemIds = new HashSet<>();

        Event apply(Plan plan, Command c) {
            required(c.type,40);
            return switch (c.type) {
                case "START" -> {
                    currentPageId = plan.pages.getFirst().id;
                    plan.pages.forEach(p -> pageStates.put(p.id,"NOT_STARTED"));
                    pageStates.put(currentPageId,"IN_PROGRESS");
                    yield new Event("STARTED",currentPageId,Map.of());
                }
                case "NAVIGATE" -> navigate(plan,c);
                case "SET_PAGE_STATUS" -> {
                    Page p = plan.page(c.pageId);
                    if (!List.of("DONE","SKIPPED","IN_PROGRESS").contains(required(c.status,20)))
                        throw invalid("Неверное состояние страницы");
                    if (c.status.equals(pageStates.get(p.id))) yield null;
                    if ("DONE".equals(c.status) && !c.confirmOpenItems &&
                            p.items.stream().anyMatch(i -> !checkedItemIds.contains(i.id)))
                        throw invalid("На странице есть открытые пункты");
                    pageStates.put(p.id,c.status);
                    yield new Event("PAGE_STATUS",p.id,Map.of("status",c.status));
                }
                case "SET_ITEM" -> {
                    Page p = plan.page(c.pageId);
                    if (c.checked == null || p.items.stream().noneMatch(i -> i.id.equals(c.itemId)))
                        throw invalid("Пункт не найден");
                    if (checkedItemIds.contains(c.itemId) == c.checked) yield null;
                    if (c.checked) checkedItemIds.add(c.itemId);
                    else checkedItemIds.remove(c.itemId);
                    yield new Event("ITEM_CHANGED",p.id,Map.of("itemId",c.itemId,"checked",c.checked));
                }
                case "ADD_NOTE" -> {
                    if (c.pageId != null) plan.page(c.pageId);
                    yield new Event("NOTE_ADDED",c.pageId,Map.of("text",required(c.text,8000).strip(),
                        "noteId",UUID.randomUUID()));
                }
                case "FINISH" -> {
                    if (!c.confirmed) throw invalid("Подтвердите завершение");
                    yield new Event("FINISHED",null,Map.of("summary",optional(c.summary,8000)));
                }
                default -> throw invalid("Неизвестное действие");
            };
        }

        private Event navigate(Plan plan, Command c) {
            int index = plan.pages.indexOf(plan.page(currentPageId));
            UUID target = switch (required(c.mode,20)) {
                case "GOTO" -> plan.page(c.pageId).id;
                case "BACK" -> backStack.isEmpty() ? null : backStack.removeLast();
                case "NEXT" -> index+1 < plan.pages.size() ? plan.pages.get(index+1).id : null;
                case "PREVIOUS" -> index > 0 ? plan.pages.get(index-1).id : null;
                default -> null;
            };
            if (target == null) throw invalid("Переход недоступен");
            if (currentPageId.equals(target)) return null;
            if (!"BACK".equals(c.mode)) backStack.add(currentPageId);
            currentPageId = target;
            pageStates.replace(target,"NOT_STARTED","IN_PROGRESS");
            return new Event("NAVIGATED",target,Map.of("mode",c.mode));
        }
    }

    static String required(String value, int limit) {
        if (value == null || value.isBlank()) throw invalid("Заполните обязательные поля");
        return optional(value,limit);
    }

    static String optional(String value, int limit) {
        if (value != null && (value.length() > limit || value.indexOf(0) >= 0))
            throw invalid("Недопустимый текст или превышен лимит " + limit);
        return value == null ? "" : value;
    }

    static ResponseStatusException invalid(String message) {
        return new ResponseStatusException(UNPROCESSABLE_ENTITY,message);
    }
}
