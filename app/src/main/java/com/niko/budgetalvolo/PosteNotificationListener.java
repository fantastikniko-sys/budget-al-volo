package com.niko.budgetalvolo;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * v0.4 ibrida anti-doppione. Legge SOLO:
 * - notifiche acquisti Google Wallet (package esatto
 *   com.google.android.apps.walletnfcrel) e, con filtro stretto,
 *   notifiche transazione Google Play services che citano Google
 *   Pay/Wallet e un pagamento: importo+esercente -> spesa automatica;
 * - notifiche Poste Italiane (package contenente "poste"): se hanno un
 *   importo riconoscibile diventano spesa automatica; se sono il
 *   generico "Hai un movimento in uscita su POSTEPAY EVOLUTION" senza
 *   importo (carta fisica / online), creano un movimento "da
 *   completare" e una notifica dell'app per inserire l'importo.
 *   Anti-doppione uno-a-uno con Wallet entro 10 minuti: vedi Store.
 *
 * Il nome classe resta quello della v0.1 di proposito: stesso
 * componente, il permesso di accesso alle notifiche già concesso
 * resta valido dopo l'aggiornamento.
 *
 * Nessun dato lascia il telefono: l'app non ha il permesso Internet.
 */
public class PosteNotificationListener extends NotificationListenerService {
    static final String WALLET_PKG = "com.google.android.apps.walletnfcrel";
    static final String GMS_PKG = "com.google.android.gms";
    static final String CHANNEL_ID = "movimenti_da_completare";
    static final String EXTRA_PENDING_ID = "complete_pending_id";

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            String pkg = sbn.getPackageName() == null ? "" : sbn.getPackageName();
            boolean wallet = WALLET_PKG.equals(pkg);
            boolean gms = GMS_PKG.equals(pkg);
            boolean poste = pkg.toLowerCase(Locale.ITALIAN).contains("poste");
            if (!wallet && !gms && !poste) return;
            if (pkg.equals(getPackageName())) return;

            Notification n = sbn.getNotification();
            if (n == null || n.extras == null) return;
            Bundle ex = n.extras;
            String title = str(ex.getCharSequence(Notification.EXTRA_TITLE));
            String text = str(ex.getCharSequence(Notification.EXTRA_BIG_TEXT));
            if (text.isEmpty()) text = str(ex.getCharSequence(Notification.EXTRA_TEXT));
            String sub = str(ex.getCharSequence(Notification.EXTRA_SUB_TEXT));
            String body = (text + " " + sub).trim();
            long ts = sbn.getPostTime() > 0 ? sbn.getPostTime()
                : System.currentTimeMillis();

            if (poste) {
                handlePoste(pkg, sbn, title, body, ts);
                return;
            }
            if (gms && !looksLikeGooglePayTransaction(title, body)) return;
            String source = wallet ? "Google Wallet" : "Google Pay";
            PaymentParser.Result r = PaymentParser.parse(title, body);
            if (r == null) {
                Store.recordDiagnostic(this, source, ts, title, body,
                    "ignorata (nessun pagamento riconosciuto)", false);
                return;
            }
            String hash = sha256(pkg + "|" + sbn.getKey() + "|" + ts
                + "|" + title + "|" + body);
            Store.AutoResult res = Store.addAutomatic(this, r.cents, r.merchant,
                source, hash, ts);
            if (res.removedPendingId != null) {
                cancelPendingNotification(this, res.removedPendingId);
            }
            Store.recordDiagnostic(this, source, ts, title, body,
                res.added
                    ? "spesa automatica " + PaymentParser.formatEuro(r.cents)
                        + " · " + r.merchant
                        + (res.removedPendingId != null
                            ? " (pendente Poste assorbito)" : "")
                    : "duplicata assorbita (spesa già registrata)",
                false);
        } catch (Exception ignored) {}
    }

    private void handlePoste(String pkg, StatusBarNotification sbn,
                             String title, String body, long ts) {
        // Se un domani Poste mette l'importo in notifica: automatica.
        PaymentParser.Result r = PaymentParser.parse(title, body);
        if (r != null) {
            String hash = sha256(pkg + "|" + sbn.getKey() + "|" + ts
                + "|" + title + "|" + body);
            Store.AutoResult res = Store.addAutomatic(this, r.cents, r.merchant,
                "Poste", hash, ts);
            if (res.removedPendingId != null) {
                cancelPendingNotification(this, res.removedPendingId);
            }
            String outcome = res.added
                ? "spesa automatica " + PaymentParser.formatEuro(r.cents)
                    + " · " + r.merchant
                : "duplicata assorbita (spesa già registrata)";
            Store.recordDiagnostic(this, "Poste", ts, title, body, outcome, false);
            Store.recordPosteDiagReport(this,
                buildPosteDiagReport(pkg, sbn, title, body, ts, outcome));
            return;
        }
        if (!PaymentParser.isGenericOutgoingMovement(title, body)) {
            String outcome = "ignorata (non è un movimento in uscita)";
            Store.recordDiagnostic(this, "Poste", ts, title, body, outcome, false);
            Store.recordPosteDiagReport(this,
                buildPosteDiagReport(pkg, sbn, title, body, ts, outcome));
            return;
        }
        // Due impronte: contenuto normalizzato (titolo/testo senza
        // cifre/punteggiatura, così le due notifiche identiche dello
        // stesso pagamento coincidono anche se cambia un dettaglio) e
        // identità notifica Android (key/id/tag/gruppo). Store assorbe
        // il doppione entro 15 minuti, anche dopo il completamento.
        String contentHash = sha256(pkg + "|" + normalize(title)
            + "|" + normalize(body));
        String identityHash = sha256(pkg + "|" + sbn.getKey() + "|"
            + sbn.getId() + "|" + sbn.getTag() + "|" + sbn.getGroupKey());
        // Hash vecchio formato v0.3: riconosce pendenti/spese ereditati.
        String legacyHash = sha256(pkg + "|" + title + "|" + body);
        Store.PosteResult res = Store.posteTrigger(this, contentHash,
            identityHash, legacyHash, ts);
        String outcome;
        boolean duplicate = res.outcome == Store.POSTE_DUPLICATE;
        if (res.outcome == Store.POSTE_CREATED) {
            outcome = "pendente creato (da completare)";
            if (res.pendingId != null) {
                showPendingNotification(this, res.pendingId);
            }
        } else if (res.outcome == Store.POSTE_ABSORBED) {
            outcome = "assorbita da spesa Wallet recente (stesso pagamento)";
        } else {
            outcome = "duplicata assorbita (stessa notifica Poste entro 15 minuti)";
        }
        Store.recordDiagnostic(this, "Poste", ts, title, body, outcome,
            duplicate);
        Store.recordPosteDiagReport(this,
            buildPosteDiagReport(pkg, sbn, title, body, ts, outcome));
    }

    /**
     * Report diagnostico v0.6 della notifica Poste, già sanitizzato:
     * cerca importo/esercente in campi nascosti (extras, bigText,
     * subText, infoText, ticker, azioni). Solo locale, ultime 3.
     * Nessuna spesa viene creata dai candidati in questa versione.
     */
    private String buildPosteDiagReport(String pkg, StatusBarNotification sbn,
            String title, String body, long ts, String outcome) {
        Notification n = sbn.getNotification();
        Bundle ex = n == null ? null : n.extras;
        LinkedHashSet<String> candidates = new LinkedHashSet<>();
        StringBuilder sb = new StringBuilder();
        SimpleDateFormat fmt = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.ITALIAN);
        sb.append("Budget al volo v0.6 — diagnostica notifica Poste\n");
        sb.append("(sanitizzata: email/IBAN/token/cifre lunghe mascherati; "
            + "controlla comunque prima di condividere)\n");
        sb.append("Data/ora: ").append(fmt.format(new Date(ts))).append('\n');
        sb.append("Package: ").append(pkg).append('\n');
        if (n != null) {
            if (Build.VERSION.SDK_INT >= 26) {
                sb.append("ChannelId: ").append(safe(n.getChannelId())).append('\n');
            }
            sb.append("Category: ").append(safe(n.category)).append('\n');
            sb.append("Group: ").append(safe(n.getGroup())).append('\n');
            sb.append("SortKey: ").append(safe(n.getSortKey())).append('\n');
            sb.append("Ticker: ").append(safe(str(n.tickerText))).append('\n');
            sb.append("When: ").append(n.when > 0 ? fmt.format(new Date(n.when)) : "-")
                .append(" · Number: ").append(n.number)
                .append(" · Visibility: ").append(n.visibility).append('\n');
            sb.append("Flags: ").append(n.flags).append(" (")
                .append(flagNames(n.flags)).append(")\n");
        }
        sb.append("Id: ").append(sbn.getId())
            .append(" · Tag: ").append(sbn.getTag() == null ? "-"
                : "hash:" + shortHash(sbn.getTag()))
            .append(" · Key: hash:").append(shortHash(sbn.getKey()))
            .append(" · GroupKey: hash:").append(shortHash(sbn.getGroupKey()))
            .append('\n');
        sb.append("Ongoing: ").append(sbn.isOngoing())
            .append(" · Clearable: ").append(sbn.isClearable()).append('\n');

        sb.append("Titolo visibile: ").append(safe(title)).append('\n');
        sb.append("Testo visibile: ").append(safe(body)).append('\n');
        addCandidates(candidates, "titolo", PosteDiag.sanitize(title));
        addCandidates(candidates, "testo", PosteDiag.sanitize(body));

        // Azioni: solo titoli, mai PendingIntent/token.
        if (n != null && n.actions != null && n.actions.length > 0) {
            sb.append("Azioni (").append(n.actions.length).append("):\n");
            for (int i = 0; i < n.actions.length; i++) {
                String at = str(n.actions[i].title);
                sb.append("  - ").append(safe(at)).append('\n');
                addCandidates(candidates, "azione[" + i + "]",
                    PosteDiag.sanitize(at));
            }
        } else {
            sb.append("Azioni: nessuna\n");
        }
        sb.append("ContentIntent: ")
            .append(n != null && n.contentIntent != null ? "presente" : "assente")
            .append(" (destinazione/deep link non ricavabili in sicurezza "
                + "da PendingIntent; eventuali URL negli extras sono sotto, "
                + "con query rimossa)\n");

        if (ex != null) {
            List<String> keys = new ArrayList<>(ex.keySet());
            Collections.sort(keys);
            sb.append("Extras (").append(keys.size()).append(" chiavi):\n");
            for (String key : keys) {
                Object val;
                try { val = ex.get(key); } catch (Exception e) { val = null; }
                sb.append("  ").append(key).append(" = ")
                    .append(formatExtraValue(key, val, candidates, 0)).append('\n');
            }
        } else {
            sb.append("Extras: assenti\n");
        }

        sb.append("Candidati importo/esercente:\n");
        if (candidates.isEmpty()) {
            sb.append("  nessun possibile importo/esercente trovato nei campi "
                + "della notifica\n");
        } else {
            for (String cand : candidates) sb.append("  - ").append(cand).append('\n');
            sb.append("  (solo evidenziazione diagnostica: nessuna spesa "
                + "automatica creata da questi campi in v0.6)\n");
        }
        sb.append("Esito app: ").append(outcome).append('\n');
        String report = sb.toString();
        if (report.length() > 14000) {
            report = report.substring(0, 14000) + "\n…[report troncato]\n";
        }
        return report;
    }

    private void addCandidates(LinkedHashSet<String> candidates,
                               String field, String sanitizedValue) {
        candidates.addAll(PosteDiag.amountCandidates(field, sanitizedValue));
        String mc = PosteDiag.merchantCandidate(field, sanitizedValue);
        if (mc != null) candidates.add(mc);
    }

    private String formatExtraValue(String key, Object val,
            LinkedHashSet<String> candidates, int depth) {
        if (val == null) return "[null]";
        String type = val.getClass().getSimpleName();
        if (PosteDiag.isSensitiveKey(key)) {
            return "[" + type + " mascherato: chiave sensibile]";
        }
        if (val instanceof CharSequence) {
            String s = PosteDiag.sanitize(val.toString());
            addCandidates(candidates, key, s);
            return "[" + type + "] " + PosteDiag.clip(s, 300);
        }
        if (val instanceof Boolean) return "[Boolean] " + val;
        if (val instanceof Number) {
            String s = String.valueOf(val);
            addCandidates(candidates, key, s);
            // Numeri lunghi non-importo (timestamp/ID): mascherati.
            if (s.replaceAll("[^0-9]", "").length() >= 10
                    && PosteDiag.amountCandidates(key, s).isEmpty()) {
                return "[" + type + "] ••••";
            }
            return "[" + type + "] " + s;
        }
        if (val instanceof CharSequence[] || val instanceof String[]) {
            Object[] arr = (Object[]) val;
            StringBuilder sb = new StringBuilder();
            sb.append('[').append(type).append(" x").append(arr.length).append("] ");
            for (int i = 0; i < arr.length && i < 10; i++) {
                if (i > 0) sb.append(" | ");
                String s = PosteDiag.sanitize(
                    arr[i] == null ? "" : arr[i].toString());
                addCandidates(candidates, key + "[" + i + "]", s);
                sb.append(PosteDiag.clip(s, 160));
            }
            if (arr.length > 10) sb.append(" | …");
            return sb.toString();
        }
        if (val instanceof int[]) return "[int[]] " + PosteDiag.sanitize(
            Arrays.toString((int[]) val));
        if (val instanceof long[]) return "[long[]] " + PosteDiag.sanitize(
            Arrays.toString((long[]) val));
        if (val instanceof boolean[]) return "[boolean[]] "
            + Arrays.toString((boolean[]) val);
        if (val instanceof double[]) return "[double[]] " + PosteDiag.sanitize(
            Arrays.toString((double[]) val));
        if (val instanceof float[]) return "[float[]] " + PosteDiag.sanitize(
            Arrays.toString((float[]) val));
        if (val instanceof Bundle && depth < 1) {
            Bundle b = (Bundle) val;
            List<String> keys = new ArrayList<>(b.keySet());
            Collections.sort(keys);
            StringBuilder sb = new StringBuilder();
            sb.append("[Bundle ").append(keys.size()).append(" chiavi]");
            for (String k : keys) {
                Object v;
                try { v = b.get(k); } catch (Exception e) { v = null; }
                sb.append("\n    ").append(key).append('.').append(k)
                    .append(" = ").append(formatExtraValue(
                        key + "." + k, v, candidates, depth + 1));
            }
            return sb.toString();
        }
        // Bitmap/Icon/PendingIntent/Parcelable vari: solo tipo, mai contenuto.
        return "[tipo non testuale: " + type + "]";
    }

    private String safe(String s) {
        if (s == null || s.trim().isEmpty()) return "-";
        return PosteDiag.clip(PosteDiag.sanitize(s), 300);
    }

    private String shortHash(String s) {
        return s == null ? "-" : sha256(s).substring(0, 12);
    }

    private String flagNames(int flags) {
        List<String> names = new ArrayList<>();
        if ((flags & Notification.FLAG_ONGOING_EVENT) != 0) names.add("ONGOING");
        if ((flags & Notification.FLAG_NO_CLEAR) != 0) names.add("NO_CLEAR");
        if ((flags & Notification.FLAG_FOREGROUND_SERVICE) != 0) names.add("FG_SERVICE");
        if ((flags & Notification.FLAG_GROUP_SUMMARY) != 0) names.add("GROUP_SUMMARY");
        if ((flags & Notification.FLAG_AUTO_CANCEL) != 0) names.add("AUTO_CANCEL");
        if ((flags & Notification.FLAG_LOCAL_ONLY) != 0) names.add("LOCAL_ONLY");
        if ((flags & Notification.FLAG_ONLY_ALERT_ONCE) != 0) names.add("ONLY_ALERT_ONCE");
        if ((flags & Notification.FLAG_SHOW_LIGHTS) != 0) names.add("SHOW_LIGHTS");
        if ((flags & Notification.FLAG_INSISTENT) != 0) names.add("INSISTENT");
        return names.isEmpty() ? "nessun flag noto" : join(names);
    }

    private String join(List<String> parts) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) sb.append('|');
            sb.append(parts.get(i));
        }
        return sb.toString();
    }

    /** Normalizza per l'impronta contenuto: minuscole, via cifre e
     *  punteggiatura, spazi collassati. */
    static String normalize(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.ITALIAN)
            .replaceAll("\\d+", " ")
            .replaceAll("[^a-zàèéìòù ]", " ")
            .replaceAll("\\s{2,}", " ").trim();
    }

    /** Notifica propria: tocco -> MainActivity con dialogo importo. */
    static void showPendingNotification(Context ctx, String pendingId) {
        try {
            NotificationManager nm = (NotificationManager)
                ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                    "Movimenti da completare", NotificationManager.IMPORTANCE_DEFAULT);
                ch.setDescription("Movimento Postepay rilevato senza importo: "
                    + "tocca per inserire quanto hai speso.");
                nm.createNotificationChannel(ch);
            }
            Intent intent = new Intent(ctx, MainActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            intent.putExtra(EXTRA_PENDING_ID, pendingId);
            PendingIntent pi = PendingIntent.getActivity(ctx,
                pendingId.hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, CHANNEL_ID)
                : new Notification.Builder(ctx);
            Notification notif = b
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .setContentTitle("Movimento Postepay rilevato")
                .setContentText("Tocca per inserire l'importo speso")
                .setStyle(new Notification.BigTextStyle().bigText(
                    "Movimento Postepay rilevato senza importo (carta fisica "
                    + "o online). Tocca per inserire importo ed esercente: "
                    + "il budget si aggiorna subito."))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build();
            // Senza permesso POST_NOTIFICATIONS (Android 13+) notify() è
            // semplicemente ignorata: il pendente resta visibile in app.
            nm.notify(notificationId(pendingId), notif);
        } catch (Exception ignored) {}
    }

    static void cancelPendingNotification(Context ctx, String pendingId) {
        try {
            NotificationManager nm = (NotificationManager)
                ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(notificationId(pendingId));
        } catch (Exception ignored) {}
    }

    private static int notificationId(String pendingId) {
        return 7000 + Math.abs(pendingId.hashCode() % 100000);
    }

    /** Play services manda di tutto: accetta solo transazioni Google Pay/Wallet esplicite. */
    private static boolean looksLikeGooglePayTransaction(String title, String body) {
        String low = (title + " " + body).toLowerCase(Locale.ITALIAN);
        boolean googlePay = low.contains("google pay") || low.contains("google wallet");
        boolean payment = low.contains("pagato") || low.contains("pagamento")
            || low.contains("acquisto") || low.contains("paid")
            || low.contains("payment") || low.contains("purchase");
        return googlePay && payment;
    }

    private static String str(CharSequence cs) { return cs == null ? "" : cs.toString().trim(); }

    private static String sha256(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte bb : d) sb.append(String.format("%02x", bb));
            return sb.toString();
        } catch (Exception e) { return String.valueOf(s.hashCode()); }
    }
}
