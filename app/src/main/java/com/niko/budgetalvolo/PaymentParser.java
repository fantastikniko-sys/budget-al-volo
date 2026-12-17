package com.niko.budgetalvolo;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parser puro (niente Android): testabile anche da desktop.
 * v0.2: pensato per le notifiche acquisti Google Wallet / Google Pay.
 * La notifica Poste generica senza importo ("Hai un movimento in uscita
 * su POSTEPAY EVOLUTION") deve dare null: senza importo niente spesa.
 */
public final class PaymentParser {
    public static final class Result {
        public final long cents;
        public final String merchant;
        Result(long cents, String merchant) { this.cents = cents; this.merchant = merchant; }
    }

    // 12,50 € | €12.50 | EUR 1.234,56 | 1,234.56 euro
    private static final Pattern AMOUNT = Pattern.compile(
        "(?i)(?:€|eur(?:o)?\\b)\\s*(-?\\d{1,3}(?:[.,\\s]\\d{3})*(?:[.,]\\d{1,2})?|-?\\d+(?:[.,]\\d{1,2})?)"
        + "|(-?\\d{1,3}(?:[.,\\s]\\d{3})*(?:[.,]\\d{1,2})?|-?\\d+(?:[.,]\\d{1,2})?)\\s*(?:€|eur(?:o)?\\b)");

    private static final String[] EXPENSE_WORDS = {
        "pagamento", "pagato", "hai pagato", "acquisto", "addebito", "addebitato",
        "spesa", "hai speso", "payment", "paid", "purchase", "you paid",
        "transazione", "operazione", "pos"
    };
    // Indicatori carta: formato tipico Wallet "12,50 € • Postepay Evolution ••1234"
    private static final String[] CARD_WORDS = {
        "postepay", "carta", "card", "visa", "mastercard", "maestro",
        "••", "google pay", "google wallet"
    };
    private static final String[] REJECT_WORDS = {
        // entrate / rimborsi
        "accredito", "accreditato", "rimborso", "refund", "stipendio",
        "hai ricevuto", "you received", "versamento ricevuto",
        "bonifico ricevuto", "cashback accreditato", "ricarica ricevuta",
        // pass, offerte, fedeltà, viaggi: non sono pagamenti
        "carta fedeltà", "carta fedelta", "loyalty", "punti", "points",
        "offerta", "offer", "sconto", "discount", "coupon", "promo",
        "risparmia", "save ", "consiglio", "tip:", "suggerimento",
        "carta d'imbarco", "boarding", "volo", "flight", "gate",
        "biglietto aggiunto", "pass aggiunto", "pass updated",
        "aggiornamento pass", "check-in", "prenotazione confermata"
    };
    private static final String[] GENERIC_TITLES = {
        "google wallet", "google pay", "pagamento", "payment", "acquisto",
        "poste italiane", "postepay", "notifica", "hai pagato", "you paid"
    };

    private PaymentParser() {}

    public static Result parse(String title, String text) {
        String t = title == null ? "" : title.trim();
        String x = text == null ? "" : text.trim();
        String all = (t + " " + x).trim();
        if (all.isEmpty()) return null;
        String low = all.toLowerCase(Locale.ITALIAN);

        for (String w : REJECT_WORDS) if (low.contains(w)) return null;

        Matcher m = AMOUNT.matcher(all);
        long bestCents = -1;
        int bestScore = Integer.MIN_VALUE;
        while (m.find()) {
            String num = m.group(1) != null ? m.group(1) : m.group(2);
            if (num == null) continue;
            long cents = toCents(num);
            if (cents <= 0 || cents > 100000000L) continue; // max 1.000.000 €
            int start = Math.max(0, m.start() - 45);
            String before = low.substring(start, m.start());
            int score = 0;
            if (containsAny(before, EXPENSE_WORDS)) score += 10;
            // Saldo/disponibilità NON sono la spesa
            if (before.contains("saldo") || before.contains("disponibil")
                    || before.contains("residuo") || before.contains("plafond")
                    || before.contains("balance")) score -= 50;
            if (bestCents < 0 || score > bestScore) { bestScore = score; bestCents = cents; }
        }
        if (bestCents <= 0 || bestScore < -40) return null;

        // Serve un contesto di pagamento: parola di spesa, indicatore carta,
        // oppure titolo-esercente con importo nel testo (formato Wallet).
        boolean expenseCtx = containsAny(low, EXPENSE_WORDS);
        boolean cardCtx = containsAny(low, CARD_WORDS);
        boolean merchantTitle = isMerchantTitle(t) && AMOUNT.matcher(x).find();
        // "SUPERMARKET X — 12,50 €": esercente + trattino + importo
        boolean dashAmount = Pattern.compile("^.{2,60}?\\s*[—–-]\\s*(?:€|eur|\\d)").matcher(all).find();
        if (!expenseCtx && !cardCtx && !merchantTitle && !dashAmount) return null;

        return new Result(bestCents, extractMerchant(t, x, all));
    }

    private static final String[] OUTGOING_WORDS = {
        "movimento in uscita", "addebito", "addebitato", "pagamento",
        "prelievo", "spesa", "utilizzo carta", "operazione in uscita"
    };
    private static final String[] NOT_OUTGOING_WORDS = {
        "accredito", "accreditato", "rimborso", "movimento in entrata",
        "hai ricevuto", "versamento ricevuto", "bonifico ricevuto",
        "ricarica ricevuta", "stipendio", "cashback",
        "rifiutato", "rifiutata", "negato", "negata", "declined",
        "non riuscito", "non riuscita", "annullato", "annullata"
    };

    /**
     * Notifica Poste generica di movimento in uscita senza importo
     * (es. "Hai un movimento in uscita su POSTEPAY EVOLUTION"):
     * non è una spesa conteggiabile, ma un trigger da completare.
     * Accrediti/rimborsi/pagamenti rifiutati non sono trigger.
     */
    public static boolean isGenericOutgoingMovement(String title, String text) {
        String all = ((title == null ? "" : title) + " "
            + (text == null ? "" : text)).trim();
        if (all.isEmpty()) return false;
        String low = all.toLowerCase(Locale.ITALIAN);
        if (containsAny(low, NOT_OUTGOING_WORDS)) return false;
        return containsAny(low, OUTGOING_WORDS);
    }

    private static boolean containsAny(String s, String[] words) {
        for (String w : words) if (s.contains(w)) return true;
        return false;
    }

    private static boolean isMerchantTitle(String title) {
        if (title == null) return false;
        String t = title.trim();
        if (t.length() < 2 || t.length() > 60) return false;
        String low = t.toLowerCase(Locale.ITALIAN);
        for (String g : GENERIC_TITLES) if (low.equals(g) || low.startsWith(g + " ")) return false;
        if (AMOUNT.matcher(t).find()) return false;
        return true;
    }

    static long toCents(String num) {
        try {
            String s = num.trim().replace(" ", "").replace("\u00A0", "");
            boolean neg = s.startsWith("-");
            if (neg) s = s.substring(1);
            if (s.contains(",") && s.contains(".")) {
                // L'ultimo separatore è quello decimale: 1.234,56 oppure 1,234.56
                if (s.lastIndexOf(',') > s.lastIndexOf('.')) s = s.replace(".", "").replace(",", ".");
                else s = s.replace(",", "");
            } else if (s.contains(",")) {
                s = s.replace(",", ".");
            }
            double v = Double.parseDouble(s);
            long c = Math.round(v * 100.0);
            return neg ? -c : c;
        } catch (Exception e) { return -1; }
    }

    private static String extractMerchant(String title, String text, String all) {
        String[] patterns = {
            "(?i)(?:presso|esercente[:\\s]+|negozio[:\\s]+)\\s*([^\\n\\r.,;|•·]{2,60})",
            "(?i)(?:hai pagato|pagato|pagamento|acquisto|paid|payment)\\b[^\\n\\r]{0,40}?\\b(?:da|a|at|to)\\s+([^\\n\\r.,;|•·]{2,60})",
            "(?i)\\bat\\s+([A-Z0-9][^\\n\\r.,;|•·]{1,59})",
            "(?i)\\bPOS\\s+([^\\n\\r.,;|•·]{2,60})"
        };
        for (String p : patterns) {
            Matcher m = Pattern.compile(p).matcher(all);
            if (m.find()) {
                String v = cleanMerchant(m.group(1));
                if (v != null) return v;
            }
        }
        // "SUPERMERCATO X — 12,50 €" / "Supermercato X - 12,50 €"
        Matcher dash = Pattern.compile("^(.{2,60}?)\\s*[—–-]\\s*(?:€|eur|\\d)").matcher(all);
        if (dash.find()) {
            String v = cleanMerchant(dash.group(1));
            if (v != null && !isGeneric(v)) return v;
        }
        // Formato Wallet: titolo = esercente, testo = importo + carta
        if (isMerchantTitle(title)) {
            String v = cleanMerchant(title);
            if (v != null) return v;
        }
        return "Pagamento Google Wallet";
    }

    private static boolean isGeneric(String v) {
        String low = v.toLowerCase(Locale.ITALIAN);
        for (String g : GENERIC_TITLES) if (low.equals(g)) return true;
        return false;
    }

    private static String cleanMerchant(String raw) {
        if (raw == null) return null;
        String v = raw.trim()
            .replaceAll("(?i)\\s+(con|with)\\s+(postepay|carta|card|visa|mastercard).*$", "")
            .replaceAll("(?i)\\s+(il|alle|del|in data|on)\\s+\\d.*$", "")
            .replaceAll("[:\\s]+\\d.*$", "")
            .replaceAll("[\\s•·|]+$", "")
            .replaceAll("\\s{2,}", " ").trim();
        if (v.length() < 2) return null;
        String low = v.toLowerCase(Locale.ITALIAN);
        if (low.startsWith("euro") || low.startsWith("eur ") || low.contains("postepay evolution")) return null;
        if (v.length() > 48) v = v.substring(0, 48).trim();
        return v;
    }

    public static String formatEuro(long cents) {
        long abs = Math.abs(cents);
        String s = String.format(Locale.ITALIAN, "%d,%02d €", abs / 100, abs % 100);
        return cents < 0 ? "-" + s : s;
    }
}
