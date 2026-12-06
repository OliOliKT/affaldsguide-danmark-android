package com.simpleweb.affaldsguidedanmark;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class CalendarFavouriteAddressesTest {
    private CalendarApi.Address address(String municipality, String id, String label) {
        return new CalendarApi.Address(municipality, id, label);
    }
    @Test public void multipleFavouritesSurviveSerializationInInsertionOrder() {
        CalendarApi.Address home=address("Frederiksberg","21","Kronprinsesse Sofies Vej 21");
        CalendarApi.Address second=address("København","42","Testvej 42");
        List<CalendarApi.Address> entries=CalendarFavouriteAddresses.toggled(Collections.emptyList(),home);
        entries=CalendarFavouriteAddresses.toggled(entries,second);
        List<CalendarApi.Address> loaded=CalendarFavouriteAddresses.read(CalendarFavouriteAddresses.encode(entries));
        assertEquals(2,loaded.size());
        assertEquals(home.label,loaded.get(0).label);
        assertTrue(CalendarFavouriteAddresses.matches(second,loaded.get(1)));
    }
    @Test public void removingOneFavouriteKeepsTheOther() {
        CalendarApi.Address a=address("Frederiksberg","1","Address 1"),b=address("København","2","Address 2");
        List<CalendarApi.Address> result=CalendarFavouriteAddresses.toggled(Arrays.asList(a,b),a);
        assertEquals(1,result.size());assertTrue(CalendarFavouriteAddresses.matches(b,result.get(0)));
        assertEquals(2,CalendarFavouriteAddresses.toggled(result,a).size());
    }
    @Test public void providerIdsAreScopedToTheirMunicipality() {
        CalendarApi.Address a=address("Frederiksberg","1","Same label"),b=address("København","1","Same label");
        assertFalse(CalendarFavouriteAddresses.matches(a,b));
        assertTrue(CalendarFavouriteAddresses.matches(a,address(" frederiksberg ","1","Updated label")));
        assertEquals(2,CalendarFavouriteAddresses.toggled(Collections.singletonList(a),b).size());
    }
    @Test public void readingFiltersIncompleteAndDuplicateRecords() {
        String json="[null,{\"id\":\"1\"},{\"id\":\"1\",\"municipality\":\"Frederiksberg\",\"label\":\"First\"},{\"id\":\"1\",\"municipality\":\"frederiksberg\",\"label\":\"Duplicate\"}]";
        List<CalendarApi.Address> values=CalendarFavouriteAddresses.read(json);
        assertEquals(1,values.size());assertEquals("First",values.get(0).label);
        assertTrue(CalendarFavouriteAddresses.read("[]").isEmpty());
    }
    @Test public void renameSurvivesReloadWithoutChangingIdentityOrOtherFavourites() {
        CalendarApi.Address home=address("Frederiksberg","1","Street 1");
        CalendarApi.Address other=address("København","1","Street 2");
        List<CalendarApi.Address> updated=CalendarFavouriteAddresses.renamed(Arrays.asList(home,other),home,"  Hjem  ");
        List<CalendarApi.Address> loaded=CalendarFavouriteAddresses.read(CalendarFavouriteAddresses.encode(updated));
        assertEquals("Hjem",loaded.get(0).displayName());
        assertEquals("Street 1",loaded.get(0).label);
        assertTrue(CalendarFavouriteAddresses.matches(home,loaded.get(0)));
        assertEquals("Street 2",loaded.get(1).displayName());
        assertNull(home.nickname);
        loaded=CalendarFavouriteAddresses.renamed(loaded,home,"  ");
        assertEquals("Street 1",loaded.get(0).displayName());
        assertNull(loaded.get(0).nickname);
    }
    @Test public void oldFavouritesWithoutNamesRemainUsable() {
        List<CalendarApi.Address> loaded=CalendarFavouriteAddresses.read(
                "[{\"id\":\"1\",\"municipality\":\"Frederiksberg\",\"label\":\"Street 1\"}]");
        assertNull(loaded.get(0).nickname);
        assertEquals("Street 1",loaded.get(0).displayName());
    }
    @Test public void widgetCyclesThroughEveryFavouriteAndWrapsAround() {
        CalendarApi.Address a=address("Frederiksberg","1","A");
        CalendarApi.Address b=address("København","1","B");
        CalendarApi.Address c=address("Rudersdal","3","C");
        List<CalendarApi.Address> choices=Arrays.asList(a,b,c);
        assertSame(b,CalendarFavouriteAddresses.nextWidgetAddress(a,choices));
        assertSame(c,CalendarFavouriteAddresses.nextWidgetAddress(b,choices));
        assertSame(a,CalendarFavouriteAddresses.nextWidgetAddress(c,choices));
        assertEquals(3,CalendarFavouriteAddresses.widgetChoices(b,choices).size());
    }
    @Test public void widgetHandlesNoFavouritesAndAnUnsavedCurrentAddress() {
        CalendarApi.Address current=address("Fanø","1","Current");
        CalendarApi.Address other=address("Rudersdal","2","Other");
        assertNull(CalendarFavouriteAddresses.nextWidgetAddress(null,Collections.emptyList()));
        assertSame(current,CalendarFavouriteAddresses.nextWidgetAddress(current,Collections.emptyList()));
        assertSame(other,CalendarFavouriteAddresses.nextWidgetAddress(current,Collections.singletonList(other)));
        CalendarApi.Address named=new CalendarApi.Address("Fanø","1","Current","Sommerhus");
        assertEquals("Sommerhus",CalendarFavouriteAddresses.widgetChoices(current,Collections.singletonList(named)).get(0).displayName());
    }
}
