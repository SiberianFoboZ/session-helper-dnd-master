package local.helper;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static local.helper.Game.*;

class GameTest {
    final UUID a = UUID.randomUUID(), b = UUID.randomUUID(), task = UUID.randomUUID();
    final Plan plan = new Plan(List.of(new Page(a,"Вход","",List.of(new Item(task,"Осмотреть"))),
                                      new Page(b,"Выход","",List.of())));
    final Progress state = new Progress();

    Event run(String type,UUID page,String mode,String status) {
        return state.apply(plan,new Command(type,page,mode,task,true,status,null,null,false,false,null));
    }

    @Test void backPreservesProgress() {
        plan.validate();
        run("START",null,null,null);
        assertThrows(ResponseStatusException.class,() -> run("SET_PAGE_STATUS",a,null,"DONE"));
        run("SET_ITEM",a,null,null);
        assertNull(run("SET_ITEM",a,null,null));
        run("SET_PAGE_STATUS",a,null,"DONE");
        run("NAVIGATE",null,"NEXT",null);
        assertEquals(b,state.currentPageId);
        run("NAVIGATE",null,"BACK",null);
        assertEquals(a,state.currentPageId);
        assertEquals("DONE",state.pageStates.get(a));
        assertTrue(state.checkedItemIds.contains(task));
        assertThrows(ResponseStatusException.class,() -> run("NAVIGATE",null,"BACK",null));
    }

    @Test void rejectInvalidData() {
        assertThrows(ResponseStatusException.class,() -> new Plan(List.of()).validate());
        assertThrows(ResponseStatusException.class,() -> new Plan(List.of(plan.page(a),plan.page(a))).validate());
        assertThrows(ResponseStatusException.class,() -> run("SET_ITEM",b,null,null));
        assertThrows(ResponseStatusException.class,() -> run("ADD_NOTE",a,null,null));
        assertThrows(ResponseStatusException.class,() -> run("FINISH",null,null,null));
    }

    @Test void pinsAndBranches() {
        var pinned=plan.addPin(a,task).addPin(null,task);
        pinned.validate();
        assertEquals(Set.of(task),pinned.pinned());
        assertThrows(ResponseStatusException.class,()->pinned.addPin(a,task));
        for(var links:List.of(List.of(a),List.of(b,b),List.of(task)))
            assertThrows(ResponseStatusException.class,()->new Plan(List.of(
                new Page(a,"A","",List.of(),links,List.of()),plan.page(b))).validate());
        new Plan(List.of(new Page(a,"A","",List.of(),List.of(b),List.of()),
            new Page(b,"B","",List.of(),List.of(a),List.of()))).validate();
    }
}
