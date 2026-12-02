package com.example.petstore.admin;

import static org.junit.Assert.*;

import com.example.petstore.room.PetRecord;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class CareRecordSearchTest {

    @Test
    public void phoneSearchAcceptsSpacesCountryCodeAndPartialNumbers() {
        CareCustomer customer = new CareCustomer("a", "Minh An", "0901 234 567", "");
        assertTrue(CareRecordSearch.matches(customer, "+84 901 234 567"));
        assertTrue(CareRecordSearch.matches(customer, "0084901234567"));
        assertTrue(CareRecordSearch.matches(customer, "234567"));
        assertFalse(CareRecordSearch.matches(customer, "098"));
        assertFalse(CareRecordSearch.matches(customer, ""));
        assertFalse(CareRecordSearch.matches(null, "090"));
    }

    @Test
    public void suggestionsKeepDifferentCustomersWhoShareAPhoneNumber() {
        CareCustomer first = new CareCustomer("a", "An", "0901234567", "");
        CareCustomer second = new CareCustomer("b", "Bình", "0901234567", "");
        CareCustomer other = new CareCustomer("c", "Chi", "0987654321", "");
        List<CareCustomer> found =
                CareRecordSearch.suggestions(Arrays.asList(second, other, first), "090");
        assertEquals(2, found.size());
        assertSame(first, found.get(0));
        assertSame(second, found.get(1));
    }

    private PetRecord record(String id, String date) {
        PetRecord record = new PetRecord();
        record.firestoreId = id;
        record.startDate = date;
        record.endDate = date;
        return record;
    }

    @Test
    public void datesSortByActualDayMonthAndYearAndUnknownDatesStayLast() {
        PetRecord older = record("older", "31/12/2025");
        PetRecord january = record("january", "1/1/2026");
        PetRecord november = record("november", "11/11/2026");
        PetRecord latest = record("latest", "2026-12-01");
        PetRecord invalid = record("invalid", "31/02/2026");
        List<PetRecord> input = Arrays.asList(older, invalid, november, january, latest);
        assertEquals(
                Arrays.asList(latest, november, january, older, invalid),
                CareRecordSearch.recentFirst(input));
        assertSame(older, input.get(0));
    }

    @Test
    public void olderRecordsWithMissingDatesAreStillIncludedInAStableOrder() {
        PetRecord a = record("a", null), b = record("b", "");
        assertEquals(Arrays.asList(a, b), CareRecordSearch.recentFirst(Arrays.asList(b, a)));
    }
}
