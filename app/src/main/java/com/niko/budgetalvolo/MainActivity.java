package com.niko.budgetalvolo;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * UI v0.5-grafica-pro: stessa logica v0.4, presentazione in stile
 * mockup approvati (dark/nero + verde lime, card premium, badge fonte).
 */
public class MainActivity extends Activity {
    static final int BG = Color.parseColor("#050805");
    static final int CARD = Color.parseColor("#10160C");
    static final int CARD2 = Color.parseColor("#161E10");
    static final int TILE = Color.parseColor("#1C2A10");
    static final int BORDER = Color.parseColor("#2C3D1C");
    static final int LIME = Color.parseColor("#A8E10C");
    static final int LIME_DARK_TEXT = Color.parseColor("#0B1203");
    static final int WHITE = Color.parseColor("#F5F8EF");
    static final int GREY = Color.parseColor("#AEB8A0");
    static final int GREY_DIM = Color.parseColor("#7E8A70");
    static final int RED = Color.parseColor("#FF6B6B");
    static final int AMBER = Color.parseColor("#FFC24B");

    private LinearLayout root;
    private TextView remainingView, detailView, percentBadge;
    private ProgressBar progress;
    private LinearLayout statusView;
    private LinearLayout listView;
    private LinearLayout pendingView;
    private LinearLayout diagView;
    private String pendingToOpen;
    private boolean diagExpanded;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(26), dp(20), dp(36));
        scroll.addView(root);
        setContentView(scroll);
        buildUi();
        requestNotificationPermission();
        handleIntent(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent == null) return;
        String id = intent.getStringExtra(PosteNotificationListener.EXTRA_PENDING_ID);
        if (id != null && !id.isEmpty()) pendingToOpen = id;
    }

    /** Android 13+: senza questo permesso niente notifica propria,
        ma il pendente resta comunque visibile in app. */
    private void requestNotificationPermission() {
        try {
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                        != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(
                    new String[]{"android.permission.POST_NOTIFICATIONS"}, 42);
            }
        } catch (Exception ignored) {}
    }

    @Override protected void onResume() { super.onResume(); refresh(); }

    private void buildUi() {
        // --- Header pulito, come mockup ---
        root.addView(text("Budget al volo", 32, WHITE, true));
        String month = new SimpleDateFormat("MMMM", Locale.ITALIAN).format(new Date());
        if (!month.isEmpty()) month = Character.toUpperCase(month.charAt(0)) + month.substring(1);
        TextView sub = text(month + " · periodo in corso", 14, GREY, false);
        sub.setPadding(0, dp(3), 0, dp(18));
        root.addView(sub);

        // --- Card budget premium ---
        LinearLayout card = budgetCard();
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = text("TI RESTANO", 13, LIME, true);
        label.setLetterSpacing(0.08f);
        topRow.addView(label, new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        percentBadge = badge("0% usato", LIME);
        topRow.addView(percentBadge);
        card.addView(topRow);

        remainingView = text("300,00 €", 46, WHITE, true);
        remainingView.setPadding(0, dp(6), 0, dp(2));
        card.addView(remainingView);
        detailView = text("", 14, GREY, false);
        card.addView(detailView);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setProgressDrawable(progressDrawable());
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(9));
        pp.topMargin = dp(16);
        card.addView(progress, pp);
        root.addView(card);

        // --- Azioni principali affiancate ---
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ap.topMargin = dp(14);
        actions.setLayoutParams(ap);
        Button setBudget = primaryButton("Imposta budget", new View.OnClickListener() {
            public void onClick(View v) { askBudget(); }
        });
        actions.addView(setBudget, new LinearLayout.LayoutParams(0, dp(54), 1f));
        Button addManual = secondaryButton("Aggiungi spesa", new View.OnClickListener() {
            public void onClick(View v) { askManual(); }
        });
        LinearLayout.LayoutParams amp = new LinearLayout.LayoutParams(0, dp(54), 1f);
        amp.leftMargin = dp(10);
        actions.addView(addManual, amp);
        root.addView(actions);

        // --- Card status (ricostruita in refresh) ---
        statusView = new LinearLayout(this);
        statusView.setOrientation(LinearLayout.VERTICAL);
        root.addView(statusView);

        // --- Da completare ---
        pendingView = new LinearLayout(this);
        pendingView.setOrientation(LinearLayout.VERTICAL);
        root.addView(pendingView);

        // --- Spese registrate ---
        TextView h = text("Spese registrate", 20, WHITE, true);
        h.setPadding(0, dp(26), 0, dp(4));
        root.addView(h);
        root.addView(text("Tocca una spesa per eliminarla se è sbagliata.", 13, GREY_DIM, false));
        listView = new LinearLayout(this);
        listView.setOrientation(LinearLayout.VERTICAL);
        root.addView(listView);

        // --- Strumenti secondari ---
        TextView tools = text("Strumenti", 16, GREY, true);
        tools.setPadding(0, dp(28), 0, dp(2));
        root.addView(tools);
        root.addView(toolButton("Attiva lettura notifiche (Wallet + Poste)",
            new View.OnClickListener() {
                public void onClick(View v) { openListenerSettings(); }
            }));
        root.addView(toolButton("Prova parser: incolla notifica Wallet",
            new View.OnClickListener() {
                public void onClick(View v) { askTest(); }
            }));
        Button clear = toolButton("Azzera spese (nuovo periodo)",
            new View.OnClickListener() {
                public void onClick(View v) { confirmClear(); }
            });
        clear.setTextColor(RED);
        root.addView(clear);

        // --- Diagnostica discreta ---
        diagView = new LinearLayout(this);
        diagView.setOrientation(LinearLayout.VERTICAL);
        root.addView(diagView);
    }

    private void openListenerSettings() {
        startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
    }

    private void refresh() {
        if (remainingView == null) return;
        long budget = Store.budgetCents(this);
        long spent = Store.spentCents(this);
        long remaining = budget - spent;
        remainingView.setText(PaymentParser.formatEuro(remaining));
        remainingView.setTextColor(remaining < 0 ? RED : WHITE);
        long pct = budget > 0 ? Math.round(spent * 100.0 / budget) : 0;
        detailView.setText("Budget " + PaymentParser.formatEuro(budget)
            + "  ·  Speso " + PaymentParser.formatEuro(spent));
        percentBadge.setText(pct + "% usato");
        progress.setProgress(budget > 0 ? (int) Math.min(100, spent * 100 / budget) : 0);

        renderStatus(isListenerEnabled());
        renderPendings();
        renderExpenses();
        renderDiag();
    }

    /** Card status: ibrida attiva (scudo) o avviso con azione. */
    private void renderStatus(boolean enabled) {
        statusView.removeAllViews();
        LinearLayout card = card();
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        card.setLayoutParams(lp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(iconTile(enabled ? R.drawable.ic_shield : R.drawable.ic_warning,
            enabled ? LIME : AMBER));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.leftMargin = dp(12);
        texts.setLayoutParams(tp);
        texts.addView(text(enabled ? "Modalità ibrida attiva" : "Lettura notifiche non attiva",
            16, WHITE, true));
        texts.addView(text(enabled
            ? "Wallet automatico · fisico/online da notifica Poste · dati solo sul telefono"
            : "Attiva “Budget al volo” per registrare le spese dalle notifiche Wallet e Poste.",
            13, GREY, false));
        row.addView(texts);
        card.addView(row);

        if (!enabled) {
            Button enable = primaryButton("Attiva lettura notifiche",
                new View.OnClickListener() {
                    public void onClick(View v) { openListenerSettings(); }
                });
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
            bp.topMargin = dp(12);
            enable.setLayoutParams(bp);
            card.addView(enable);
            TextView note = text("Poi in Google Wallet → Impostazioni → Notifiche attiva quelle sugli acquisti.",
                12, GREY_DIM, false);
            note.setPadding(0, dp(8), 0, 0);
            card.addView(note);
        }
        statusView.addView(card);
    }

    private void renderExpenses() {
        listView.removeAllViews();
        List<Store.Expense> list = Store.expenses(this);
        if (list.isEmpty()) {
            LinearLayout empty = card();
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(10);
            empty.setLayoutParams(lp);
            empty.addView(text("Ancora nessuna spesa", 16, WHITE, true));
            TextView t = text("Paga con Google Wallet per la registrazione automatica, oppure con carta/online e completa il movimento Poste.",
                13, GREY, false);
            t.setPadding(0, dp(4), 0, 0);
            empty.addView(t);
            listView.addView(empty);
            return;
        }
        SimpleDateFormat fmt = new SimpleDateFormat("dd/MM HH:mm", Locale.ITALIAN);
        for (int i = 0; i < list.size(); i++) {
            final int idx = i;
            final Store.Expense e = list.get(i);
            LinearLayout row = card();
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(10);
            row.setLayoutParams(lp);

            row.addView(iconTile(sourceIcon(e.source), LIME));

            LinearLayout center = new LinearLayout(this);
            center.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            cp.leftMargin = dp(12); cp.rightMargin = dp(8);
            center.setLayoutParams(cp);
            TextView merchant = text(e.merchant, 16, WHITE, true);
            merchant.setMaxLines(1);
            merchant.setEllipsize(android.text.TextUtils.TruncateAt.END);
            center.addView(merchant);
            center.addView(text(fmt.format(new Date(e.ts)) + " · " + sourceLabel(e.source),
                12, GREY, false));
            row.addView(center);

            LinearLayout right = new LinearLayout(this);
            right.setOrientation(LinearLayout.VERTICAL);
            right.setGravity(Gravity.END);
            right.addView(text("-" + PaymentParser.formatEuro(e.cents), 16, WHITE, true));
            TextView b = badge(sourceBadge(e.source), LIME);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bp.topMargin = dp(4);
            b.setLayoutParams(bp);
            right.addView(b);
            row.addView(right);

            final String label = "-" + PaymentParser.formatEuro(e.cents) + " · " + e.merchant;
            row.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Eliminare questa spesa?")
                        .setMessage(label)
                        .setPositiveButton("Elimina", new android.content.DialogInterface.OnClickListener() {
                            public void onClick(android.content.DialogInterface d, int w) {
                                Store.removeAt(MainActivity.this, idx); refresh();
                            }
                        })
                        .setNegativeButton("Annulla", null).show();
                }
            });
            listView.addView(row);
        }
    }

    /** Diagnostica locale discreta: ultima notifica rilevante, esito e
     *  contatore doppioni Poste assorbiti. Niente lascia il telefono. */
    private void renderDiag() {
        if (diagView == null) return;
        diagView.removeAllViews();
        TextView h = text("Diagnostica locale", 14, GREY_DIM, true);
        h.setPadding(0, dp(26), 0, dp(6));
        diagView.addView(h);
        LinearLayout row = card();
        SimpleDateFormat fmt = new SimpleDateFormat("dd/MM HH:mm", Locale.ITALIAN);
        int dup = Store.posteDuplicateCount(this);
        long dupTs = Store.posteDuplicateLastTs(this);
        String dupLine = "Notifiche Poste duplicate assorbite: " + dup
            + (dup > 0 && dupTs > 0
                ? " (ultima " + fmt.format(new Date(dupTs)) + ")" : "");
        row.addView(text(dupLine, 12, GREY_DIM, false));
        Store.Diag d = Store.diagnostic(this);
        if (d.ts > 0) {
            String last = "Ultima notifica: " + d.source + " · "
                + fmt.format(new Date(d.ts)) + "\n"
                + (d.title.isEmpty() ? "" : d.title + "\n")
                + (d.text.isEmpty() ? "" : d.text + "\n")
                + "Esito: " + d.outcome;
            TextView lastView = text(last, 12, GREY_DIM, false);
            lastView.setPadding(0, dp(6), 0, 0);
            row.addView(lastView);
        } else {
            TextView none = text("Ultima notifica: nessuna ancora vista.", 12, GREY_DIM, false);
            none.setPadding(0, dp(6), 0, 0);
            row.addView(none);
        }
        TextView note = text("Se Poste manda due notifiche identiche per lo stesso pagamento entro 15 minuti, ne conto una sola. Se invece erano due pagamenti veri ravvicinati, aggiungi il secondo a mano.", 12, GREY_DIM, false);
        note.setPadding(0, dp(8), 0, 0);
        row.addView(note);

        // --- Diagnostica extras Poste v0.6 ---
        final java.util.List<String> reports = Store.posteDiagReports(this);
        TextView posteHead = text("Diagnostica notifica Poste (extras)", 13, GREY, true);
        posteHead.setPadding(0, dp(14), 0, dp(4));
        row.addView(posteHead);
        if (reports.isEmpty()) {
            row.addView(text("Nessun report ancora: al prossimo pagamento fisico/online, qui troverai i campi nascosti della notifica Poste (sanitizzati) per capire se l'importo è presente.", 12, GREY_DIM, false));
        } else {
            final String allReports = joinReports(reports);
            row.addView(text("Report salvati: " + reports.size()
                + " (ultime notifiche Poste). Testo già sanitizzato, ma controllalo prima di condividerlo. Niente viene inviato automaticamente.", 12, GREY_DIM, false));
            Button toggle = secondaryButton(diagExpanded
                ? "Nascondi report Poste" : "Mostra report Poste",
                new View.OnClickListener() {
                    public void onClick(View v) {
                        diagExpanded = !diagExpanded; refresh();
                    }
                });
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
            tp.topMargin = dp(10);
            toggle.setLayoutParams(tp);
            row.addView(toggle);
            if (diagExpanded) {
                TextView reportView = text(allReports, 11, GREY, false);
                reportView.setTypeface(android.graphics.Typeface.MONOSPACE);
                reportView.setTextIsSelectable(true);
                reportView.setPadding(dp(10), dp(10), dp(10), dp(10));
                reportView.setBackground(rounded(BG, BORDER, 12));
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
                rp.topMargin = dp(8);
                reportView.setLayoutParams(rp);
                row.addView(reportView);
            }
            LinearLayout btns = new LinearLayout(this);
            btns.setOrientation(LinearLayout.HORIZONTAL);
            Button copy = primaryButton("Copia diagnostica",
                new View.OnClickListener() {
                    public void onClick(View v) { copyDiag(allReports); }
                });
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, dp(48), 1f);
            cp.topMargin = dp(10);
            copy.setLayoutParams(cp);
            btns.addView(copy);
            Button share = secondaryButton("Condividi",
                new View.OnClickListener() {
                    public void onClick(View v) { shareDiag(allReports); }
                });
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, dp(48), 1f);
            sp.topMargin = dp(10); sp.leftMargin = dp(8);
            share.setLayoutParams(sp);
            btns.addView(share);
            row.addView(btns);
        }
        Button clearDiag = secondaryButton("Cancella diagnostica",
            new View.OnClickListener() {
                public void onClick(View v) {
                    Store.clearDiagnostics(MainActivity.this);
                    diagExpanded = false;
                    toast("Diagnostica cancellata");
                    refresh();
                }
            });
        clearDiag.setTextColor(RED);
        LinearLayout.LayoutParams cdp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        cdp.topMargin = dp(8);
        clearDiag.setLayoutParams(cdp);
        row.addView(clearDiag);
        diagView.addView(row);
    }

    private String joinReports(java.util.List<String> reports) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < reports.size(); i++) {
            if (i > 0) sb.append("\n----- report precedente -----\n");
            sb.append(reports.get(i));
        }
        return sb.toString();
    }

    private void copyDiag(String report) {
        try {
            ClipboardManager cm = (ClipboardManager)
                getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText(
                    "Budget al volo diagnostica Poste", report));
                toast("Diagnostica copiata: incollala in chat");
            }
        } catch (Exception e) { toast("Copia non riuscita"); }
    }

    private void shareDiag(String report) {
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_SUBJECT,
                "Budget al volo — diagnostica notifica Poste");
            send.putExtra(Intent.EXTRA_TEXT, report);
            startActivity(Intent.createChooser(send, "Condividi diagnostica"));
        } catch (Exception e) { toast("Condivisione non riuscita"); }
    }

    private String sourceLabel(String source) {
        if ("Google Wallet".equals(source)) return "automatica";
        if ("Google Pay".equals(source)) return "automatica";
        if ("Poste".equals(source)) return "automatica da Poste";
        if ("Poste completata".equals(source)) return "completata";
        if ("notifica".equals(source)) return "automatica";
        if ("manuale".equals(source)) return "manuale";
        return source;
    }

    private String sourceBadge(String source) {
        if ("Google Wallet".equals(source) || "Google Pay".equals(source)) return "WALLET";
        if ("Poste".equals(source) || "Poste completata".equals(source)) return "POSTE";
        if ("manuale".equals(source)) return "MANUALE";
        if ("prova parser".equals(source)) return "PROVA";
        return "AUTO";
    }

    private int sourceIcon(String source) {
        if ("Google Wallet".equals(source) || "Google Pay".equals(source))
            return R.drawable.ic_bolt;
        if ("Poste".equals(source) || "Poste completata".equals(source))
            return R.drawable.ic_check;
        if ("manuale".equals(source)) return R.drawable.ic_edit;
        return R.drawable.ic_card;
    }

    private void renderPendings() {
        if (pendingView == null) return;
        pendingView.removeAllViews();
        List<Store.Pending> pendings = Store.pendings(this);
        if (pendings.isEmpty()) return;

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, dp(26), 0, dp(4));
        head.addView(text("Da completare", 20, WHITE, true),
            new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(badge(String.valueOf(pendings.size()), LIME));
        pendingView.addView(head);
        pendingView.addView(text("Movimenti Postepay rilevati senza importo (carta fisica/online). Inserisci quanto hai speso: non invento importi.", 13, GREY, false));

        SimpleDateFormat fmt = new SimpleDateFormat("dd/MM HH:mm", Locale.ITALIAN);
        for (final Store.Pending pend : pendings) {
            LinearLayout row = card();
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(10);
            row.setLayoutParams(lp);

            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            top.addView(iconTile(R.drawable.ic_bell, LIME));
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tp.leftMargin = dp(12);
            texts.setLayoutParams(tp);
            texts.addView(text("Movimento Postepay", 16, WHITE, true));
            texts.addView(text(fmt.format(new Date(pend.ts)) + " · in attesa di importo",
                12, GREY, false));
            top.addView(texts);
            row.addView(top);

            LinearLayout btns = new LinearLayout(this);
            btns.setOrientation(LinearLayout.HORIZONTAL);
            Button complete = primaryButton("Inserisci importo", new View.OnClickListener() {
                public void onClick(View v) { askComplete(pend); }
            });
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, dp(50), 2f);
            bp.topMargin = dp(12);
            complete.setLayoutParams(bp);
            btns.addView(complete);
            Button delete = secondaryButton("Elimina", new View.OnClickListener() {
                public void onClick(View v) {
                    Store.removePending(MainActivity.this, pend.id);
                    PosteNotificationListener.cancelPendingNotification(
                        MainActivity.this, pend.id);
                    refresh();
                }
            });
            LinearLayout.LayoutParams dp2 = new LinearLayout.LayoutParams(0, dp(50), 1f);
            dp2.topMargin = dp(12); dp2.leftMargin = dp(8);
            delete.setLayoutParams(dp2);
            btns.addView(delete);
            row.addView(btns);
            pendingView.addView(row);
        }
        if (pendingToOpen != null) {
            for (Store.Pending pend : pendings) {
                if (pend.id.equals(pendingToOpen)) {
                    pendingToOpen = null;
                    askComplete(pend);
                    break;
                }
            }
            pendingToOpen = null;
        }
    }

    private void askComplete(final Store.Pending pend) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        final EditText amount = input("Importo speso, es. 12,50", true);
        final EditText merchant = input("Esercente (facoltativo), es. Supermercato", false);
        box.addView(amount); box.addView(merchant);
        SimpleDateFormat fmt = new SimpleDateFormat("dd/MM HH:mm", Locale.ITALIAN);
        new AlertDialog.Builder(this)
            .setTitle("Movimento Postepay " + fmt.format(new Date(pend.ts)))
            .setMessage("Quanto hai speso? L'esercente è facoltativo.")
            .setView(box)
            .setPositiveButton("Salva spesa", new android.content.DialogInterface.OnClickListener() {
                public void onClick(android.content.DialogInterface d, int w) {
                    long cents = PaymentParser.toCents(amount.getText().toString().trim());
                    if (cents <= 0) { toast("Importo non valido"); refresh(); return; }
                    boolean created = Store.completePending(MainActivity.this,
                        pend.id, cents, merchant.getText().toString());
                    PosteNotificationListener.cancelPendingNotification(
                        MainActivity.this, pend.id);
                    toast(created ? "Spesa aggiunta: " + PaymentParser.formatEuro(cents)
                        : "Già registrata automaticamente, niente doppione");
                    refresh();
                }
            })
            .setNegativeButton("Più tardi", null).show();
    }

    private boolean isListenerEnabled() {
        String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        if (flat == null) return false;
        ComponentName cn = new ComponentName(this, PosteNotificationListener.class);
        return flat.contains(cn.flattenToString()) || flat.contains(getPackageName());
    }

    private void askBudget() {
        EditText in = input("300", true);
        in.setText(String.valueOf(Store.budgetCents(this) / 100));
        dialog("Budget totale in euro", in, new Runnable() { public void run() {
            long cents = PaymentParser.toCents(in.getText().toString().trim());
            if (cents < 0) { toast("Importo non valido"); return; }
            Store.setBudgetCents(MainActivity.this, cents); refresh(); toast("Budget impostato");
        } });
    }

    private void askManual() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        EditText amount = input("Importo, es. 12,50", true);
        EditText merchant = input("Dove, es. Supermercato", false);
        box.addView(amount); box.addView(merchant);
        new AlertDialog.Builder(this).setTitle("Spesa a mano").setView(box)
            .setPositiveButton("Aggiungi", new android.content.DialogInterface.OnClickListener() {
                public void onClick(android.content.DialogInterface d, int w) {
                long cents = PaymentParser.toCents(amount.getText().toString().trim());
                if (cents <= 0) { toast("Importo non valido"); return; }
                String m = merchant.getText().toString().trim();
                Store.add(MainActivity.this, cents, m.isEmpty() ? "Spesa manuale" : m, "manuale", "");
                refresh();
                }
            }).setNegativeButton("Annulla", null).show();
    }

    private void askTest() {
        EditText in = input("Incolla titolo + testo della notifica Google Wallet (senza numeri carta)", false);
        in.setMinLines(3);
        dialog("Prova riconoscimento", in, new Runnable() { public void run() {
            final PaymentParser.Result r = PaymentParser.parse("", in.getText().toString());
            if (r == null) {
                new AlertDialog.Builder(MainActivity.this)
                    .setTitle("Non riconosciuta")
                    .setMessage("Da questo testo non ricavo una spesa. Se è una vera notifica Google Wallet di un pagamento, mandami il testo (senza numeri carta) e la taro. Le notifiche Poste senza importo non si possono conteggiare.")
                    .setPositiveButton("OK", null).show();
                return;
            }
            new AlertDialog.Builder(MainActivity.this)
                .setTitle("Riconosciuta")
                .setMessage(PaymentParser.formatEuro(r.cents) + " · " + r.merchant
                    + "\nVuoi aggiungerla alle spese?")
                .setPositiveButton("Aggiungi spesa", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        Store.add(MainActivity.this, r.cents, r.merchant, "prova parser", "");
                        refresh();
                    }
                })
                .setNegativeButton("Solo prova, non aggiungere", null).show();
        } });
    }

    private void confirmClear() {
        new AlertDialog.Builder(this).setTitle("Azzerare le spese?")
            .setMessage("Il budget resta, lo speso torna a zero e anche i movimenti da completare vengono rimossi. Diagnostica e anti-doppione restano attivi. Utile a inizio periodo.")
            .setPositiveButton("Azzera", new android.content.DialogInterface.OnClickListener() {
                public void onClick(android.content.DialogInterface d, int w) {
                    Store.clear(MainActivity.this); refresh();
                }
            })
            .setNegativeButton("Annulla", null).show();
    }

    // --- helpers UI ---
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        t.setIncludeFontPadding(false);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private GradientDrawable rounded(int fill, int stroke, int radiusDp) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(fill);
        bg.setCornerRadius(dp(radiusDp));
        if (stroke != 0) bg.setStroke(dp(1), stroke);
        return bg;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        c.setBackground(rounded(CARD, BORDER, 18));
        return c;
    }

    private LinearLayout budgetCard() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(20), dp(18), dp(20), dp(18));
        GradientDrawable bg = new GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            new int[]{Color.parseColor("#16220D"), Color.parseColor("#0C1307")});
        bg.setCornerRadius(dp(22));
        bg.setStroke(dp(1), BORDER);
        c.setBackground(bg);
        return c;
    }

    private TextView badge(String s, int color) {
        TextView t = text(s, 11, color, true);
        t.setLetterSpacing(0.06f);
        t.setPadding(dp(10), dp(4), dp(10), dp(4));
        t.setBackground(rounded(TILE, BORDER, 999));
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private LinearLayout iconTile(int resId, int tint) {
        LinearLayout tile = new LinearLayout(this);
        tile.setGravity(Gravity.CENTER);
        tile.setBackground(rounded(TILE, BORDER, 12));
        tile.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        ImageView iv = new ImageView(this);
        iv.setImageResource(resId);
        iv.setColorFilter(tint);
        tile.addView(iv, new LinearLayout.LayoutParams(dp(22), dp(22)));
        return tile;
    }

    private LayerDrawable progressDrawable() {
        GradientDrawable track = new GradientDrawable();
        track.setColor(Color.parseColor("#26331A"));
        track.setCornerRadius(dp(999));
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(LIME);
        fill.setCornerRadius(dp(999));
        ClipDrawable clip = new ClipDrawable(fill, Gravity.LEFT, ClipDrawable.HORIZONTAL);
        LayerDrawable layers = new LayerDrawable(
            new android.graphics.drawable.Drawable[]{track, clip});
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        return layers;
    }

    private Button baseButton(String label, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextSize(15);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(48));
        b.setOnClickListener(click);
        return b;
    }

    private Button primaryButton(String label, View.OnClickListener click) {
        Button b = baseButton(label, click);
        b.setTextColor(LIME_DARK_TEXT);
        b.setBackground(rounded(LIME, 0, 14));
        return b;
    }

    private Button secondaryButton(String label, View.OnClickListener click) {
        Button b = baseButton(label, click);
        b.setTextColor(WHITE);
        b.setBackground(rounded(CARD2, BORDER, 14));
        return b;
    }

    private Button toolButton(String label, View.OnClickListener click) {
        Button b = secondaryButton(label, click);
        b.setTextSize(14);
        b.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        b.setPadding(dp(16), 0, dp(16), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
        lp.topMargin = dp(8);
        b.setLayoutParams(lp);
        return b;
    }

    private EditText input(String hint, boolean numeric) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(numeric ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL
                               : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        return e;
    }

    private void dialog(String title, EditText in, Runnable ok) {
        new AlertDialog.Builder(this).setTitle(title).setView(in)
            .setPositiveButton("OK", new android.content.DialogInterface.OnClickListener() {
                public void onClick(android.content.DialogInterface d, int w) { ok.run(); }
            })
            .setNegativeButton("Annulla", null).show();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
