package com.niko.budgetalvolo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Diagnostica notifica Poste v0.6 (pura, niente Android: testabile
 * da desktop). Scopo: scoprire se la notifica Poste generica senza
 * importo visibile contiene importo/esercente in campi nascosti
 * (extras/bigText/subText/azioni...). Qui vivono solo sanitizzazione
 * forte e rilevamento candidati monetari: nessuna spesa viene creata
 * dai campi nascosti in questa versione.
 *
 * Sanitizzazione: email, IBAN, URL con query/token, sequenze lunghe
 * di cifre (carte/conti/telefoni/codici), token alfanumerici lunghi e
 * valori di chiavi sensibili vengono mascherati. Importi brevi
 * (12,50 €) e nomi esercente restano leggibili: sono il dato cercato.
 */
public final class PosteDiag {

    private PosteDiag() {}

    private static final Pattern EMAIL = Pattern.compile(
        "(?i)[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}");
    private static final Pattern IBAN = Pattern.compile(
        "(?i)\\b[A-Z]{2}\\d{2}(?:[ ]?[A-Z0-9]){11,30}\\b");
    private static final Pattern URL = Pattern.compile(
        "(?i)\\b([a-z][a-z0-9+.-]{1,15})://([^/\\s?#]+)(/[^\\s?#]*)?(?:\\?[^\\s#]*)?(?:#[^\\s]*)?");
    /** 7+ cifre, anche separate da spazi/trattini: carte, conti, telefoni. */
    private static final Pattern LONG_DIGITS = Pattern.compile(
        "(?:\\d[\\s\\-]?){6,}\\d");
    /** Numero isolato di 6+ cifre: codici/OTP/ID. Gli importi in centesimi
     *  brevi (es. 1250) restano, sono un candidato da valutare. */
    private static final Pattern STANDALONE_LONG_NUMBER = Pattern.compile(
        "(?<![\\d.,])\\d{6,}(?![\\d.,])");
    /** Token alfanumerico lungo misto lettere+cifre. */
    private static final Pattern LONG_TOKEN = Pattern.compile(
        "\\b(?=[A-Za-z0-9_\\-]{24,}\\b)(?=.*\\d)(?=.*[A-Za-z])[A-Za-z0-9_\\-]+\\b");

    private static final String[] SENSITIVE_KEY_PARTS = {
        "token", "password", "passwd", "otp", "pin", "iban", "pan",
        "cvv", "cvc", "secret", "auth", "session", "cookie", "credential",
        "fiscal", "codicefiscale", "birth", "telefono", "phone", "email"
    };

    public static boolean isSensitiveKey(String key) {
        if (key == null) return false;
        String k = key.toLowerCase(Locale.ITALIAN).replaceAll("[^a-z]", "");
        for (String p : SENSITIVE_KEY_PARTS) if (k.contains(p)) return true;
        return false;
    }

    /** Sanitizza un valore testuale per report/copia/condivisione. */
    public static String sanitize(String s) {
        if (s == null) return "";
        String v = s;
        v = EMAIL.matcher(v).replaceAll("[email]");
        v = IBAN.matcher(v).replaceAll("[IBAN]");
        v = sanitizeUrls(v);
        v = LONG_TOKEN.matcher(v).replaceAll("[token]");
        v = LONG_DIGITS.matcher(v).replaceAll("••••");
        v = STANDALONE_LONG_NUMBER.matcher(v).replaceAll("••••");
        v = v.replaceAll("[\\r\\n\\t]+", " ").replaceAll("\\s{2,}", " ").trim();
        return v;
    }

    /** URL -> solo schema/host/path, query e frammento rimossi, segmenti
     *  di path che sembrano token mascherati. */
    static String sanitizeUrls(String s) {
        Matcher m = URL.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String scheme = m.group(1);
            String host = m.group(2);
            String path = m.group(3) == null ? "" : m.group(3);
            StringBuilder p = new StringBuilder();
            for (String seg : path.split("/")) {
                if (seg.isEmpty()) continue;
                p.append('/');
                if (seg.length() >= 20 && seg.matches(".*\\d.*")
                        && seg.matches(".*[A-Za-z].*")) {
                    p.append("[token]");
                } else if (seg.matches("\\d{6,}")) {
                    p.append("••••");
                } else {
                    p.append(seg);
                }
            }
            String whole = m.group(0);
            boolean hadQuery = whole.contains("?") || whole.contains("#");
            String repl = scheme + "://" + host + p
                + (hadQuery ? "?[query rimossa]" : "");
            m.appendReplacement(sb, Matcher.quoteReplacement(repl));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** Tronca un valore già sanitizzato per il report. */
    public static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max).trim() + "…";
    }

    // ---------- candidati importo/esercente ----------

    // 12,50 € | € 12.50 | EUR 1.234,56 | 18 euro
    private static final Pattern MONEY = Pattern.compile(
        "(?i)(?:€|eur(?:o)?\\b)\\s*(\\d{1,3}(?:[.,\\s]\\d{3})*(?:[.,]\\d{1,2})?|\\d+(?:[.,]\\d{1,2})?)"
        + "|(\\d{1,3}(?:[.,\\s]\\d{3})*(?:[.,]\\d{1,2})?|\\d+(?:[.,]\\d{1,2})?)\\s*(?:€|eur(?:o)?\\b)");

    private static final String[] AMOUNT_KEY_PARTS = {
        "amount", "importo", "valore", "value", "cents", "centesimi",
        "spesa", "addebito", "totale", "total", "price", "prezzo"
    };
    private static final String[] MERCHANT_KEY_PARTS = {
        "merchant", "esercente", "negozio", "shop", "store", "beneficiario",
        "destinatario", "payee", "description", "descrizione", "causale"
    };

    static boolean keyContains(String key, String[] parts) {
        if (key == null) return false;
        String k = key.toLowerCase(Locale.ITALIAN).replaceAll("[^a-z]", "");
        for (String p : parts) if (k.contains(p)) return true;
        return false;
    }

    /**
     * Cerca candidati importo in un campo già sanitizzato.
     * @return righe descrittive, es. "possibile importo trovato: 12,50 €
     *         (campo android.bigText)". Pattern monetario esplicito con
     *         valuta, oppure chiave che suggerisce importo con valore
     *         numerico. Nessuna spesa viene creata: è solo evidenziazione.
     */
    public static List<String> amountCandidates(String field, String sanitizedValue) {
        List<String> out = new ArrayList<>();
        if (sanitizedValue == null || sanitizedValue.isEmpty()) return out;
        Matcher m = MONEY.matcher(sanitizedValue);
        while (m.find()) {
            String num = m.group(1) != null ? m.group(1) : m.group(2);
            long cents = PaymentParser.toCents(num);
            if (cents > 0 && cents <= 100000000L) {
                out.add("possibile importo trovato: "
                    + PaymentParser.formatEuro(cents) + " (campo " + field + ")");
            }
        }
        if (out.isEmpty() && keyContains(field, AMOUNT_KEY_PARTS)) {
            String v = sanitizedValue.trim();
            if (v.matches("-?\\d+(?:[.,]\\d{1,2})?")) {
                long cents = PaymentParser.toCents(v);
                if (cents > 0) {
                    boolean centsKey = keyContains(field,
                        new String[]{"cents", "centesimi"});
                    out.add("possibile importo trovato: "
                        + (centsKey
                            ? PaymentParser.formatEuro(Math.round(Double.parseDouble(
                                v.replace(",", "."))))
                            : PaymentParser.formatEuro(cents))
                        + " (campo numerico " + field + " = " + v
                        + (centsKey ? ", interpretato come centesimi" : "") + ")");
                }
            }
        }
        return out;
    }

    /** Candidato esercente: chiave esplicita con valore testuale sensato. */
    public static String merchantCandidate(String field, String sanitizedValue) {
        if (sanitizedValue == null) return null;
        String v = sanitizedValue.trim();
        if (v.length() < 2 || v.length() > 80) return null;
        if (!keyContains(field, MERCHANT_KEY_PARTS)) return null;
        if (v.matches("[\\d\\s.,€-]+")) return null;
        return "possibile esercente trovato: " + v + " (campo " + field + ")";
    }
}
