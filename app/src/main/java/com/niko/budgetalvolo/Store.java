package com.niko.budgetalvolo;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/**
 * Dati locali (SharedPreferences): budget, spese, movimenti Poste
 * "da completare" (pendenti senza importo).
 *
 * Logica ibrida v0.3, anti-doppione uno-a-uno tra notifica Google
 * Wallet/Google Pay con importo e notifica Poste generica senza importo:
 * - Wallet prima, Poste dopo entro 10 minuti: il trigger Poste viene
 *   assorbito dalla spesa Wallet (che viene marcata "matchedPoste") e
 *   non nasce nessun pendente. Un secondo trigger Poste nella stessa
 *   finestra NON viene assorbito dalla stessa spesa: crea un pendente,
 *   così un secondo pagamento vero ravvicinato non si perde.
 * - Poste prima, Wallet dopo entro 10 minuti: la spesa Wallet rimuove
 *   automaticamente il pendente più vicino (uno solo).
 * - Pendente completato a mano e poi Wallet stessa spesa entro
 *   10 minuti: se importo uguale ed esercente uguale/simile (o generico),
 *   la Wallet è considerata doppione e non viene aggiunta.
 * Limite noto: due pagamenti veri distinti entro 10 minuti, uno Wallet
 * e uno fisico/online, possono essere accoppiati tra loro (pendente
 * assorbito/rimosso). In caso ambiguo resta comunque tutto visibile e
 * correggibile a mano; non viene mai inventata una spesa senza importo.
 *
 * v0.4 anti-doppione Poste: bug reale 2026-12-17, un pagamento online
 * ha generato due notifiche Poste generiche identiche e due pendenti.
 * Ora ogni trigger Poste viene registrato in un ledger locale
 * (impronta contenuto normalizzato + impronta identità notifica):
 * un secondo trigger identico/simile entro 15 minuti è un doppione
 * assorbito, anche se il primo pendente è già stato completato o
 * assorbito da Wallet. Compromesso: due pagamenti veri distinti entro
 * 15 minuti con notifica generica identica ne contano uno solo; il
 * contatore "duplicate assorbite" in app lo rende visibile e la spesa
 * mancante si può aggiungere a mano. Mai spese inventate.
 */
public final class Store {
    public static final long MATCH_WINDOW_MS = 10 * 60 * 1000L;
    static final long AUTO_DEDUP_MS = 5 * 60 * 1000L;
    /** Finestra anti-doppione per trigger Poste generici identici. */
    public static final long POSTE_DEDUP_MS = 15 * 60 * 1000L;
    private static final long TRIGGER_KEEP_MS = 24 * 60 * 60 * 1000L;

    public static final class Expense {
        public long ts; public long cents; public String merchant;
        public String source; public String hash; public boolean matchedPoste;
        Expense(long ts, long cents, String merchant, String source, String hash) {
            this(ts, cents, merchant, source, hash, false);
        }
        Expense(long ts, long cents, String merchant, String source, String hash,
                boolean matchedPoste) {
            this.ts = ts; this.cents = cents; this.merchant = merchant;
            this.source = source; this.hash = hash; this.matchedPoste = matchedPoste;
        }
    }

    /** Movimento Poste rilevato senza importo: da completare a mano. */
    public static final class Pending {
        public String id; public long ts; public String hash;
        Pending(String id, long ts, String hash) {
            this.id = id; this.ts = ts; this.hash = hash;
        }
    }

    public static final class AutoResult {
        public boolean added;
        public String removedPendingId; // pendente rimosso da questa spesa, se c'era
    }

    public static final int POSTE_CREATED = 0;
    public static final int POSTE_ABSORBED = 1;
    public static final int POSTE_DUPLICATE = 2;

    public static final class PosteResult {
        public int outcome;
        public String pendingId;
    }

    /** Trigger Poste già visto: impronte per riconoscere i doppioni. */
    public static final class PosteTrigger {
        public String contentHash; public String identityHash; public long ts;
        PosteTrigger(String contentHash, String identityHash, long ts) {
            this.contentHash = contentHash == null ? "" : contentHash;
            this.identityHash = identityHash == null ? "" : identityHash;
            this.ts = ts;
        }
    }

    /** Ultima notifica rilevante vista, per diagnostica locale. */
    public static final class Diag {
        public String source = ""; public long ts;
        public String title = ""; public String text = "";
        public String outcome = "";
    }

    private Store() {}

    // ---------- persistenza ----------

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("budget_al_volo", Context.MODE_PRIVATE);
    }

    public static long budgetCents(Context c) { return prefs(c).getLong("budget_cents", 30000L); }
    public static void setBudgetCents(Context c, long cents) {
        prefs(c).edit().putLong("budget_cents", Math.max(0, cents)).apply();
    }

    public static synchronized List<Expense> expenses(Context c) {
        List<Expense> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("expenses", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Expense(o.optLong("ts"), o.optLong("cents"),
                    o.optString("merchant", "Spesa"), o.optString("source", ""),
                    o.optString("hash", ""), o.optBoolean("matchedPoste", false)));
            }
        } catch (Exception ignored) {}
        return out;
    }

    public static synchronized List<Pending> pendings(Context c) {
        List<Pending> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("pendings", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Pending(o.optString("id", ""), o.optLong("ts"),
                    o.optString("hash", "")));
            }
        } catch (Exception ignored) {}
        return out;
    }

    public static synchronized List<PosteTrigger> posteTriggers(Context c) {
        List<PosteTrigger> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("poste_triggers", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new PosteTrigger(o.optString("ch", ""),
                    o.optString("ih", ""), o.optLong("ts")));
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static synchronized void saveAll(Context c, List<Expense> list,
                                             List<Pending> pendings) {
        saveAll(c, list, pendings, posteTriggers(c));
    }

    private static synchronized void saveAll(Context c, List<Expense> list,
            List<Pending> pendings, List<PosteTrigger> triggers) {
        try {
            JSONArray a = new JSONArray();
            for (Expense e : list) {
                JSONObject o = new JSONObject();
                o.put("ts", e.ts); o.put("cents", e.cents);
                o.put("merchant", e.merchant); o.put("source", e.source);
                o.put("hash", e.hash); o.put("matchedPoste", e.matchedPoste);
                a.put(o);
            }
            JSONArray p = new JSONArray();
            for (Pending x : pendings) {
                JSONObject o = new JSONObject();
                o.put("id", x.id); o.put("ts", x.ts); o.put("hash", x.hash);
                p.put(o);
            }
            JSONArray t = new JSONArray();
            for (PosteTrigger x : triggers) {
                JSONObject o = new JSONObject();
                o.put("ch", x.contentHash); o.put("ih", x.identityHash);
                o.put("ts", x.ts);
                t.put(o);
            }
            prefs(c).edit().putString("expenses", a.toString())
                .putString("pendings", p.toString())
                .putString("poste_triggers", t.toString()).apply();
        } catch (Exception ignored) {}
    }

    // ---------- diagnostica locale (mai inviata da nessuna parte) ----------

    /** Ripulisce titolo/testo per la diagnostica (v0.6: sanitizzazione
     *  forte PosteDiag: email/IBAN/URL-token/cifre lunghe mascherati,
     *  importi brevi conservati), testo accorciato. */
    public static String sanitizeForDiag(String s) {
        return PosteDiag.clip(PosteDiag.sanitize(s), 160);
    }

    /** Report diagnostici Poste v0.6: ultime 3 notifiche, già sanitizzati,
     *  solo SharedPreferences locali, mai inviati automaticamente. */
    public static synchronized void recordPosteDiagReport(Context c, String report) {
        if (report == null || report.isEmpty()) return;
        List<String> list = posteDiagReports(c);
        list.add(0, report);
        while (list.size() > 3) list.remove(list.size() - 1);
        try {
            JSONArray a = new JSONArray();
            for (String r : list) a.put(r);
            prefs(c).edit().putString("poste_diag_reports", a.toString()).apply();
        } catch (Exception ignored) {}
    }

    public static synchronized List<String> posteDiagReports(Context c) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("poste_diag_reports", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.optString(i, ""));
        } catch (Exception ignored) {}
        return out;
    }

    /** Cancella tutta la diagnostica locale (report Poste, ultima
     *  notifica, contatore doppioni). Budget/spese/pendenti intatti. */
    public static synchronized void clearDiagnostics(Context c) {
        prefs(c).edit()
            .remove("poste_diag_reports")
            .remove("diag_source").remove("diag_ts").remove("diag_title")
            .remove("diag_text").remove("diag_outcome")
            .remove("poste_dup_count").remove("poste_dup_last_ts")
            .apply();
    }

    public static synchronized void recordDiagnostic(Context c, String source,
            long ts, String title, String text, String outcome,
            boolean posteDuplicateAbsorbed) {
        SharedPreferences.Editor e = prefs(c).edit();
        e.putString("diag_source", source == null ? "" : source);
        e.putLong("diag_ts", ts);
        e.putString("diag_title", sanitizeForDiag(title));
        e.putString("diag_text", sanitizeForDiag(text));
        e.putString("diag_outcome", outcome == null ? "" : outcome);
        if (posteDuplicateAbsorbed) {
            e.putInt("poste_dup_count", prefs(c).getInt("poste_dup_count", 0) + 1);
            e.putLong("poste_dup_last_ts", ts);
        }
        e.apply();
    }

    public static synchronized Diag diagnostic(Context c) {
        Diag d = new Diag();
        SharedPreferences p = prefs(c);
        d.source = p.getString("diag_source", "");
        d.ts = p.getLong("diag_ts", 0);
        d.title = p.getString("diag_title", "");
        d.text = p.getString("diag_text", "");
        d.outcome = p.getString("diag_outcome", "");
        return d;
    }

    public static int posteDuplicateCount(Context c) {
        return prefs(c).getInt("poste_dup_count", 0);
    }

    public static long posteDuplicateLastTs(Context c) {
        return prefs(c).getLong("poste_dup_last_ts", 0);
    }

    // ---------- logica pura (testabile da desktop) ----------

    static boolean isAutomatic(String source) {
        return "Google Wallet".equals(source) || "Google Pay".equals(source)
            || "Poste".equals(source) || "notifica".equals(source);
    }

    static boolean isCompletedPoste(String source) {
        return "Poste completata".equals(source);
    }

    private static String normMerchant(String m) {
        return m == null ? "" : m.toLowerCase().replaceAll("[^a-z0-9]", "");
    }

    private static boolean merchantSimilar(String a, String b) {
        String x = normMerchant(a), y = normMerchant(b);
        if (x.isEmpty() || y.isEmpty()) return true; // generico: non distingue
        return x.equals(y) || x.contains(y) || y.contains(x);
    }

    private static boolean isGenericMerchant(String m) {
        String n = normMerchant(m);
        return n.isEmpty() || n.equals("pagamentopostepay")
            || n.equals("pagamentogooglewallet") || n.equals("spesamanuale")
            || n.equals("pagamento");
    }

    /**
     * Aggiunge una spesa automatica con importo (Wallet/Pay/Poste con
     * importo). Deduplica stessa notifica, stessa spesa automatica entro
     * 5 minuti (Wallet + Play services) e spesa già completata da un
     * pendente Poste entro 10 minuti. Se aggiunta, rimuove un eventuale
     * pendente Poste entro 10 minuti (lo stesso pagamento).
     */
    public static AutoResult addAutomaticToList(List<Expense> list, List<Pending> pendings,
            long cents, String merchant, String source, String hash, long ts) {
        AutoResult res = new AutoResult();
        for (Expense e : list) {
            if (hash != null && !hash.isEmpty() && hash.equals(e.hash)) return res;
            if (e.cents != cents) continue;
            long dt = Math.abs(ts - e.ts);
            if (isAutomatic(e.source) && dt < AUTO_DEDUP_MS
                    && merchantSimilar(e.merchant, merchant)) return res;
            if (isCompletedPoste(e.source) && dt <= MATCH_WINDOW_MS
                    && (isGenericMerchant(e.merchant)
                        || merchantSimilar(e.merchant, merchant))) return res;
        }
        Expense ne = new Expense(ts, cents, merchant, source,
            hash == null ? "" : hash, false);
        // Pendente Poste più vicino entro la finestra: è lo stesso pagamento.
        Pending best = null; long bestDt = Long.MAX_VALUE;
        for (Pending p : pendings) {
            long dt = Math.abs(ts - p.ts);
            if (dt <= MATCH_WINDOW_MS && dt < bestDt) { best = p; bestDt = dt; }
        }
        if (best != null) {
            pendings.remove(best);
            ne.matchedPoste = true;
            res.removedPendingId = best.id;
        }
        list.add(0, ne);
        res.added = true;
        return res;
    }

    /**
     * Trigger Poste generico senza importo.
     * 1) Anti-doppione: se un trigger identico/simile (stessa impronta
     *    contenuto normalizzato oppure stessa identità notifica) è già
     *    stato visto entro 15 minuti, è un doppione assorbito: nessun
     *    nuovo pendente/avviso, anche se il primo pendente è già stato
     *    completato, eliminato o assorbito da Wallet. Vale anche per
     *    pendenti/spese completate ereditati dalla v0.3 (stesso hash).
     * 2) Altrimenti, se una spesa automatica recente non ha ancora
     *    assorbito il suo trigger Poste, lo assorbe (uno-a-uno).
     * 3) Altrimenti crea un pendente da completare.
     * Compromesso: due pagamenti veri distinti entro 15 minuti con
     * notifica generica identica ne contano uno solo (contatore in app).
     */
    public static PosteResult posteTriggerToList(List<Expense> list, List<Pending> pendings,
            List<PosteTrigger> triggers, String contentHash, String identityHash,
            String legacyHash, long ts) {
        PosteResult res = new PosteResult();
        String ch = contentHash == null ? "" : contentHash;
        String ih = identityHash == null ? "" : identityHash;
        // Ledger: dimentica i trigger vecchi, non servono più.
        for (int i = triggers.size() - 1; i >= 0; i--) {
            if (ts - triggers.get(i).ts > TRIGGER_KEEP_MS) triggers.remove(i);
        }
        for (PosteTrigger t : triggers) {
            boolean same = (!ch.isEmpty() && ch.equals(t.contentHash))
                || (!ih.isEmpty() && ih.equals(t.identityHash));
            if (same && Math.abs(ts - t.ts) <= POSTE_DEDUP_MS) {
                res.outcome = POSTE_DUPLICATE;
                return res;
            }
        }
        // Dati ereditati v0.3 senza ledger: hash vecchio formato su
        // pendente o su spesa già completata entro la finestra = doppione.
        String lh = legacyHash == null ? "" : legacyHash;
        if (!lh.isEmpty() || !ch.isEmpty()) {
            for (Pending p : pendings) {
                if ((lh.equals(p.hash) || ch.equals(p.hash))
                        && Math.abs(ts - p.ts) <= POSTE_DEDUP_MS) {
                    res.outcome = POSTE_DUPLICATE; res.pendingId = p.id;
                    return res;
                }
            }
            for (Expense e : list) {
                if (isCompletedPoste(e.source)
                        && (lh.equals(e.hash) || ch.equals(e.hash))
                        && Math.abs(ts - e.ts) <= POSTE_DEDUP_MS) {
                    res.outcome = POSTE_DUPLICATE;
                    return res;
                }
            }
        }
        // Nuovo trigger vero: registralo prima di decidere l'esito, così
        // un suo doppione viene assorbito qualunque cosa succeda dopo.
        triggers.add(0, new PosteTrigger(ch, ih, ts));
        Expense best = null; long bestDt = Long.MAX_VALUE;
        for (Expense e : list) {
            if (!isAutomatic(e.source) || e.matchedPoste) continue;
            long dt = Math.abs(ts - e.ts);
            if (dt <= MATCH_WINDOW_MS && dt < bestDt) { best = e; bestDt = dt; }
        }
        if (best != null) {
            best.matchedPoste = true;
            res.outcome = POSTE_ABSORBED;
            return res;
        }
        String id = (ch.isEmpty() ? "p" : ch) + "@" + ts;
        pendings.add(0, new Pending(id, ts, ch));
        res.outcome = POSTE_CREATED;
        res.pendingId = id;
        return res;
    }

    /**
     * Completa un pendente con importo inserito da Niko.
     * @return true se creata la spesa; false se pendente assente o se la
     * stessa spesa risulta già registrata automaticamente (pendente
     * comunque rimosso, niente doppione).
     */
    public static boolean completePendingInList(List<Expense> list, List<Pending> pendings,
            String pendingId, long cents, String merchant) {
        Pending found = null;
        for (Pending p : pendings) if (p.id.equals(pendingId)) { found = p; break; }
        if (found == null) return false;
        pendings.remove(found);
        for (Expense e : list) {
            if (isAutomatic(e.source) && e.cents == cents
                    && Math.abs(found.ts - e.ts) <= MATCH_WINDOW_MS
                    && (isGenericMerchant(merchant)
                        || merchantSimilar(e.merchant, merchant))) {
                e.matchedPoste = true;
                return false;
            }
        }
        String m = merchant == null || merchant.trim().isEmpty()
            ? "Pagamento Postepay" : merchant.trim();
        list.add(0, new Expense(found.ts, cents, m, "Poste completata",
            found.hash, true));
        return true;
    }

    // ---------- API con persistenza ----------

    public static synchronized AutoResult addAutomatic(Context c, long cents,
            String merchant, String source, String hash, long ts) {
        List<Expense> list = expenses(c);
        List<Pending> pendings = pendings(c);
        AutoResult r = addAutomaticToList(list, pendings, cents, merchant, source, hash, ts);
        saveAll(c, list, pendings);
        return r;
    }

    public static synchronized PosteResult posteTrigger(Context c,
            String contentHash, String identityHash, String legacyHash, long ts) {
        List<Expense> list = expenses(c);
        List<Pending> pendings = pendings(c);
        List<PosteTrigger> triggers = posteTriggers(c);
        PosteResult r = posteTriggerToList(list, pendings, triggers,
            contentHash, identityHash, legacyHash, ts);
        saveAll(c, list, pendings, triggers);
        return r;
    }

    public static synchronized boolean completePending(Context c, String pendingId,
            long cents, String merchant) {
        List<Expense> list = expenses(c);
        List<Pending> pendings = pendings(c);
        boolean created = completePendingInList(list, pendings, pendingId, cents, merchant);
        saveAll(c, list, pendings);
        return created;
    }

    public static synchronized void removePending(Context c, String pendingId) {
        List<Pending> pendings = pendings(c);
        for (int i = pendings.size() - 1; i >= 0; i--) {
            if (pendings.get(i).id.equals(pendingId)) pendings.remove(i);
        }
        saveAll(c, expenses(c), pendings);
    }

    /** Spesa manuale / prova parser: mai bloccata dalla deduplica. */
    public static synchronized boolean add(Context c, long cents, String merchant,
            String source, String hash) {
        List<Expense> list = expenses(c);
        list.add(0, new Expense(System.currentTimeMillis(), cents, merchant, source,
            hash == null ? "" : hash, false));
        saveAll(c, list, pendings(c));
        return true;
    }

    public static synchronized void removeAt(Context c, int index) {
        List<Expense> list = expenses(c);
        if (index >= 0 && index < list.size()) { list.remove(index); saveAll(c, list, pendings(c)); }
    }

    /** Azzera spese/pendenti (nuovo periodo). Ledger anti-doppione e
     *  diagnostica restano: un doppione Poste in arrivo non deve
     *  ricreare un pendente subito dopo l'azzeramento. */
    public static synchronized void clear(Context c) {
        saveAll(c, new ArrayList<Expense>(), new ArrayList<Pending>(),
            posteTriggers(c));
    }

    public static long spentCents(Context c) {
        long s = 0; for (Expense e : expenses(c)) s += e.cents; return s;
    }
}
