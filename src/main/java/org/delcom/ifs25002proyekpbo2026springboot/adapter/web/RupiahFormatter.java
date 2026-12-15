package org.delcom.ifs25002proyekpbo2026springboot.adapter.web;

import org.springframework.stereotype.Component;

import java.text.NumberFormat;
import java.util.Locale;

@Component("fmt")
public class RupiahFormatter {
    private static final Locale ID_LOCALE = Locale.forLanguageTag("id-ID");

    public String rp(long amount) {
        return "Rp " + NumberFormat.getIntegerInstance(ID_LOCALE).format(amount);
    }
}
