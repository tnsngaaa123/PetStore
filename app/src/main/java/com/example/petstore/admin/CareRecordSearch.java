package com.example.petstore.admin;

import com.example.petstore.room.PetRecord;

import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class CareRecordSearch {

    private CareRecordSearch() {}

    public static String phoneDigits(String phone) {
        if (phone == null) {
            return "";
        }
        String digits = phone.replaceAll("[^0-9]", "");
        if (digits.startsWith("0084")) {
            return "0" + digits.substring(4);
        }
        if (phone.trim().startsWith("+84") || digits.length() == 11 && digits.startsWith("84")) {
            return "0" + digits.substring(2);
        }
        return digits;
    }

    public static boolean matches(CareCustomer customer, String query) {
        String digits = phoneDigits(query);
        return customer != null
                && !digits.isEmpty()
                && phoneDigits(customer.phone).contains(digits);
    }

    public static List<CareCustomer> suggestions(Collection<CareCustomer> customers, String query) {
        List<CareCustomer> matches = new ArrayList<>();
        for (CareCustomer customer : customers) {
            if (matches(customer, query)) {
                matches.add(customer);
            }
        }
        matches.sort(
                Comparator.comparing((CareCustomer customer) -> phoneDigits(customer.phone))
                        .thenComparing(customer -> customer.name)
                        .thenComparing(customer -> customer.uid));
        return matches;
    }

    public static List<PetRecord> recentFirst(List<PetRecord> records) {
        List<PetRecord> sorted = new ArrayList<>(records);
        sorted.sort(
                Comparator.comparingLong((PetRecord record) -> dateValue(record.startDate))
                        .reversed()
                        .thenComparing(
                                Comparator.comparingLong(
                                                (PetRecord record) -> dateValue(record.endDate))
                                        .reversed())
                        .thenComparing(
                                record -> record.firestoreId == null ? "" : record.firestoreId));
        return sorted;
    }

    private static long dateValue(String value) {
        if (value == null) {
            return Long.MIN_VALUE;
        }
        String date = value.trim();
        String pattern;
        if (date.matches("[0-9]{1,2}/[0-9]{1,2}/[0-9]{4}")) {
            pattern = "d/M/yyyy";
        } else if (date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
            pattern = "yyyy-MM-dd";
        } else {
            return Long.MIN_VALUE;
        }
        SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.ROOT);
        format.setLenient(false);
        ParsePosition position = new ParsePosition(0);
        Date parsed = format.parse(date, position);
        return parsed != null && position.getIndex() == date.length()
                ? parsed.getTime()
                : Long.MIN_VALUE;
    }
}
