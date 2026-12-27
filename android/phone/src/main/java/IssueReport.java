// This software is in the public domain under CC0 1.0 Universal plus a Grant of Patent License.
package org.moqui.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.text.InputFilter;
import android.text.InputType;
import android.util.AtomicFile;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/** A native editor. Anonymous issue submission with a visible diagnostics switch. */
public final class IssueReport {
    private static final String ALIAS = "issue-report-v1";
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    // Each code family names one operation of this app. Other codes record ui.unknown.
    static final java.util.Map<String,String> OPERATIONS = Diagnostics.table(
        "I","finance.transaction.save", "D","finance.transaction.save",
        "U","finance.transaction.save", "L","finance.dashboard.load",
        "W","finance.accounts.refresh");
    private static final Diagnostics recorder = new Diagnostics(OPERATIONS);
    static long now() { return System.nanoTime()/1000000L; }
    private static final String ENABLED="report-telemetry";
    /** Diagnostics stay off until the reporter turns them on. A stored choice wins. */
    static boolean consented(android.content.SharedPreferences prefs) { return prefs.getBoolean(ENABLED,false); }
    private static volatile Context application;
    private static volatile long revision;
    public static synchronized void initialize(Context host) {
        if (application!=null) return;
        Context app=host.getApplicationContext();
        if (app==null) return;
        application=app;
        loadPreference(app);
    }
    private static synchronized void loadPreference(Context app) {
        long ticket=++revision;
        IO.execute(()->{
            try {
                android.content.SharedPreferences prefs=app.getSharedPreferences("report-form",0);
                String url=bundled(app);
                boolean enabled=consented(prefs);
                synchronized(IssueReport.class) {
                    if (revision==ticket) recorder.reports(enabled,url,now());
                }
            } catch(RuntimeException locked) { synchronized(IssueReport.class){ if(revision==ticket)application=null; } }
        });
    }
    public static synchronized void stopSharing() {
        recorder.stop();
        if (application!=null)loadPreference(application);
    }
    private Switch telemetry;
    private long captured;
    private boolean configuring;
    public static void trace(String code) {
        long token=recorder.record(code,now());
        if (token >= 0) new android.os.Handler(android.os.Looper.getMainLooper())
            .postDelayed(() -> IO.execute(() -> recorder.flush(token)),5000);
    }
    private String preview="";
    static String endpoint(String url) {
        java.net.URI route=java.net.URI.create(url);
        String path=route.getPath();
        return route.resolve(path.substring(0,path.indexOf('/',1))+"/-/do/submitReport").toString();
    }
    static JSONObject packet(String url,String format) throws Exception {
        String path=java.net.URI.create(url).getPath();
        return new JSONObject().put("format",format).put("project",path.substring(path.indexOf('/',1)+1,path.indexOf("/-/issues/report"))).put("confidential",true);
    }
    private final Activity host;
    private final EditText body;
    private final TextView status;
    private final AlertDialog dialog;
    private String destination;
    private String operation, previous;
    private boolean sending;
    private Button submit;

    public static void add(Activity host, PopupMenu menu) {
        menu.getMenu().add("Report an issue").setOnMenuItemClickListener(item -> { show(host); return true; });
    }

    public static Button menu(Activity host) {
        initialize(host);
        Button trigger = new Button(host, null, android.R.attr.borderlessButtonStyle);
        trigger.setText("⋮");
        trigger.setTextSize(24);
        trigger.setPadding(0,0,0,0);
        trigger.setContentDescription("More options");
        int width = Math.round(48 * host.getResources().getDisplayMetrics().density);
        trigger.setMinWidth(width);
        trigger.setMinimumWidth(width);
        trigger.setMinHeight(width);
        trigger.setMinimumHeight(width);
        trigger.setFilterTouchesWhenObscured(true);
        trigger.setOnClickListener(view -> {
            PopupMenu popup = new PopupMenu(host, view, Gravity.END);
            add(host, popup);
            popup.show();
        });
        return trigger;
    }

    public static void show(Activity host) {
        if (host.isFinishing() || host.isDestroyed()) return;
        initialize(host);
        new IssueReport(host);
    }

    private IssueReport(Activity owner) {
        host = owner;
        // Retire the old encrypted draft without ever reading its contents.
        IO.execute(() -> new AtomicFile(new File(owner.getNoBackupFilesDir(), ALIAS)).delete());
        AlertDialog.Builder builder = new AlertDialog.Builder(host);
        Context context = builder.getContext();
        ScrollView scroll = new ScrollView(context);
        LinearLayout form = new LinearLayout(context);
        form.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * context.getResources().getDisplayMetrics().density);
        form.setPadding(pad,pad/2,pad,pad/2);
        scroll.addView(form);
        boolean dark = (context.getResources().getConfiguration().uiMode & 48) == 32;
        int ink = dark ? 0xffe7f3f3 : 0xff172b35;
        int muted = dark ? 0xffb4c8c8 : 0xff48606b;
        int paper = dark ? 0xff16292e : 0xfffafcfc;
        int teal = dark ? 0xff88dfd2 : 0xff006d68;
        int line = dark ? 0xff465e61 : 0xffb5caca;
        form.setPadding(pad,pad,pad,pad);
        form.setBackgroundColor(paper);
        TextView heading = new TextView(context);
        heading.setText("Report an issue");
        heading.setTextSize(24);
        heading.setTextColor(ink);
        heading.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        form.addView(heading);
        TextView note = new TextView(context);
        note.setText("Leave out personal details and passwords.");
        note.setTextColor(muted);
        note.setTextSize(14);
        note.setPadding(0,pad/3,0,pad);
        form.addView(note);
        body = field(form,"What went wrong?",4000,true);
        body.setTextColor(ink);
        body.setHintTextColor(muted);
        body.setTextSize(17);
        body.setPadding(pad*2/3,pad*2/3,pad*2/3,pad*2/3);
        body.setBackground(surface(paper,line,pad));
        body.setMaxLines(7);
        body.setVerticalScrollBarEnabled(true);
        status = new TextView(context);
        status.setTextColor(muted);
        status.setPadding(0,pad/2,0,0);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        form.addView(status);
        telemetry = new Switch(context);
        telemetry.setText("Include recent app actions");
        telemetry.setTextColor(ink);
        telemetry.setMinHeight(pad*3);
        telemetry.setVisibility(View.GONE);
        form.addView(telemetry);
        TextView details=new TextView(context);
        details.setTextColor(muted);
        details.setVisibility(View.GONE);
        form.addView(details);
        Button inspect=action(form,"Show details",v->{
            boolean open=details.getVisibility()!=View.VISIBLE;
            telemetry.setVisibility(open || !preview.isEmpty()?View.VISIBLE:View.GONE);
            details.setVisibility(open?View.VISIBLE:View.GONE);
            ((Button)v).setText(open?"Hide details":"Show details");
        });
        inspect.setVisibility(View.GONE);
        telemetry.setOnCheckedChangeListener((button,checked)->{
            if (configuring) return;
            synchronized(IssueReport.class) {
                revision++;
                host.getSharedPreferences("report-form",0).edit().putBoolean(ENABLED,checked).apply();
                recorder.reports(checked,destination,now());
            }
            if (!checked) {
                preview="";
                details.setText("");
                details.setVisibility(View.GONE);
                inspect.setText("Show details");
                telemetry.setText("Include actions in future reports");
            }
        });
        submit=action(form,"Send",v->submitReport());
        submit.setBackground(surface(teal,teal,pad));
        submit.setTextColor(paper);
        LinearLayout panel=new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(paper);
        panel.addView(scroll,new LinearLayout.LayoutParams(-1,-2,1f));
        form.removeView(submit);
        LinearLayout.LayoutParams footer=new LinearLayout.LayoutParams(-1,-2);
        footer.setMargins(pad,0,pad,pad/2);
        panel.addView(submit,footer);
        dialog=builder.setView(panel).setNegativeButton("Cancel",null).create();
        dialog.setOnDismissListener(ignored->{
            preview="";
            previous=operation=null;
            body.getText().clear();
        });
        if (Build.VERSION.SDK_INT>=26) scroll.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        if (Build.VERSION.SDK_INT>=29) scroll.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        submit.setEnabled(false);
        dialog.show();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        IO.execute(()->{
            String route=bundled(owner);
            owner.runOnUiThread(()->{
                if (!dialog.isShowing()) return;
                destination=route;
                if (route==null) {
                    recorder.delivered("unavailable");
                    status.setText("Issue service unavailable. Update your apps and reopen this form.");
                    return;
                }
                status.setText("Anonymous report to "+Uri.parse(route).getHost());
                boolean enabled=consented(owner.getSharedPreferences("report-form",0));
                if (enabled && !recorder.matches(recorder.version(),route,now())) recorder.reports(true,route,now());
                captured=recorder.version();
                preview=enabled?recorder.snapshot(route,now()):"";
                configuring=true;
                telemetry.setChecked(enabled);
                configuring=false;
                if (!preview.isEmpty()) {
                    details.setText(describe(preview));
                    inspect.setVisibility(View.VISIBLE);
                } else telemetry.setText("Include actions in future reports");
                if (!preview.isEmpty()) telemetry.setVisibility(View.VISIBLE);
                else { details.setText("No recent activity attached."); inspect.setVisibility(View.VISIBLE); }
                submit.setEnabled(true);
            });
        });
    }

    static String subject(String detail) {
        String first=detail.split("[\\r\\n]",2)[0];
        return first.substring(0,first.offsetByCodePoints(0,Math.min(80,first.codePointCount(0,first.length()))));
    }

    private void submitReport() {
        if (sending || destination==null) return;
        String text=body.getText().toString().trim();
        if (text.isEmpty()) { body.setError("Describe the problem"); return; }
        try {
            String url=endpoint(destination);
            JSONObject data=packet(destination,"local.issue.v1").put("title",subject(text)).put("body",text);
            if (telemetry.isChecked() && !preview.isEmpty() && recorder.matches(captured,destination,now()))
                data.put("evidence",new JSONObject(preview));
            String content=url+data.toString();
            if (!content.equals(previous)) {
                operation=UUID.randomUUID().toString();
                previous=content;
            }
            String id=operation;
            String json=data.put("operationId",id).toString();
            busy(true);
            IO.execute(()->{
                Delivery result=deliver(url,json,id,-1);
                recorder.delivered(result.reason());
                host.runOnUiThread(()->{
                    if (!dialog.isShowing()) return;
                    if (result.outcome==Delivery.DELIVERED) {
                        dialog.dismiss();
                        Toast.makeText(host,"Report submitted",Toast.LENGTH_SHORT).show();
                    } else {
                        // Keep the text so the reporter can retry.
                        busy(false);
                        status.setText(result.message());
                    }
                });
            });
        } catch(Exception error) {
            busy(false);
            status.setText("Could not send. Retry.");
        }
    }
    private void busy(boolean value) {
        sending=value;
        submit.setEnabled(!value);
        body.setEnabled(!value);
        telemetry.setEnabled(!value);
        submit.setText(value?"Sending…":"Retry");
    }
    private static android.graphics.drawable.GradientDrawable surface(int color, int border, int pad) {
        android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
        shape.setColor(color);
        shape.setStroke(Math.max(1,pad/14),border);
        shape.setCornerRadius(pad/2f);
        return shape;
    }

    private EditText field(LinearLayout parent, String label, int limit, boolean multi) {
        EditText field = new EditText(parent.getContext());
        field.setHint(label);
        field.setSaveEnabled(false);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS |
            (multi ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        field.setMinLines(multi ? 3 : 1);
        field.setGravity(Gravity.TOP | Gravity.START);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});
        parent.addView(field);
        return field;
    }

    private Button action(LinearLayout form, String label, View.OnClickListener listener) {
        Button button = new Button(form.getContext());
        button.setText(label);
        button.setMinHeight(Math.round(48*form.getResources().getDisplayMetrics().density));
        button.setAllCaps(false);
        button.setFilterTouchesWhenObscured(true);
        button.setOnClickListener(listener);
        form.addView(button);
        return button;
    }

    private String describe(String data) {
        StringBuilder out=new StringBuilder();
        try {
            org.json.JSONArray rows=new JSONObject(data).getJSONArray("events");
            for (int i=0;i<rows.length();i++) {
                JSONObject row=rows.getJSONObject(i);
                out.append("\n").append(row.getString("action")).append(" · ").append(row.getString("step"))
                    .append(" · ").append(row.getString("outcome")).append(" +").append(row.getInt("ms")).append(" ms");
            }
        } catch(Exception ignored) { return "Unavailable"; }
        return out.toString();
    }
    /** What happened to one report. The editor shows each case with its own message. */
    static final class Delivery {
        static final int DELIVERED=0, UNREACHABLE=1, REFUSED=2, UNCONFIRMED=3;
        final int outcome, status;
        Delivery(int outcome,int status) { this.outcome=outcome; this.status=status; }
        String reason() { return new String[]{"delivered","unreachable","refused","unconfirmed"}[outcome]; }
        String message() {
            switch (outcome) {
            case DELIVERED: return "Report submitted";
            case UNREACHABLE: return "Cannot reach the report server. Check your connection and VPN, then retry.";
            case REFUSED: return "The report server refused this report. HTTP "+status+".";
            default: return "No confirmation. Check your connection and retry.";
            }
        }
    }
    /** Classify an answer from the server. Only an accepted receipt for this operation confirms delivery. */
    static Delivery receipt(int status,String text,String id) {
        if (status<200 || status>=300) return new Delivery(Delivery.REFUSED,status);
        try {
            if (text==null || text.length()>2048 || text.indexOf(0)>=0) return new Delivery(Delivery.UNCONFIRMED,status);
            org.json.JSONTokener reader = new org.json.JSONTokener(text);
            JSONObject receipt = new JSONObject(reader);
            if (reader.nextClean() != 0) return new Delivery(Delivery.UNCONFIRMED,status);
            Object accepted=receipt.opt("accepted");
            if (Boolean.FALSE.equals(accepted)) return new Delivery(Delivery.REFUSED,status);
            return new Delivery(Boolean.TRUE.equals(accepted) && id.equals(receipt.opt("operationId"))
                ? Delivery.DELIVERED : Delivery.UNCONFIRMED,status);
        } catch (Exception malformed) { return new Delivery(Delivery.UNCONFIRMED,status); }
    }
    static boolean send(String endpoint,String json,String id) { return send(endpoint,json,id,-1); }
    static boolean send(String endpoint, String json, String id,long token) {
        return deliver(endpoint,json,id,token).outcome==Delivery.DELIVERED;
    }
    static Delivery deliver(String endpoint, String json, String id,long token) {
        javax.net.ssl.HttpsURLConnection connection = null;
        try {
            connection = (javax.net.ssl.HttpsURLConnection)new java.net.URL(endpoint).openConnection();
            if (token>=0 && !recorder.register(token,connection)) return new Delivery(Delivery.UNCONFIRMED,0);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(15000);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("X-App-Report","1");
            connection.setRequestProperty("Accept","application/json");
            connection.setRequestProperty("Content-Type","application/x-www-form-urlencoded; charset=UTF-8");
            byte[] bytes = ("packet=" + java.net.URLEncoder.encode(json,"UTF-8")).getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(bytes.length);
            int status;
            try {
                try (OutputStream out = connection.getOutputStream()) { out.write(bytes); }
                status = connection.getResponseCode();
            } catch (IOException unreachable) { return new Delivery(Delivery.UNREACHABLE,0); }
            if (status<200 || status>=300) return new Delivery(Delivery.REFUSED,status);
            try (InputStream in = connection.getInputStream()) {
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                byte[] block = new byte[512];
                for (int n; (n=in.read(block)) != -1;) {
                    if (buffer.size()+n > 2048) return new Delivery(Delivery.UNCONFIRMED,status);
                    buffer.write(block,0,n);
                }
                return receipt(status,buffer.toString("UTF-8"),id);
            }
        } catch (Exception unconfirmed) { return new Delivery(Delivery.UNCONFIRMED,0); }
        finally { if (connection != null) connection.disconnect(); }
    }

    static boolean validRoute(String value) {
        return value != null && value.matches("https://[A-Za-z0-9.-]+(?::[0-9]{1,5})?/[a-zA-Z0-9_-]+(?:/[a-zA-Z0-9_-][a-zA-Z0-9._-]*){2,5}/-/issues/report(?:#[a-z][a-z0-9-]{0,31}\\.issue\\.v1)?");
    }

    private static String asset(Context context) {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                context.getAssets().open("report-endpoint.txt"), StandardCharsets.UTF_8))) {
            String value = in.readLine();
            return validRoute(value) && in.readLine() == null ? value : null;
        } catch (IOException absent) { return null; }
    }

    private static final String ACTION="org.moqui.mobile.REPORT_DIRECTORY";
    private static final String KEY="MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE1a0rZjpP0sU4HszMGSI9/uIGE9y/8uDs5VYInbc26b9U8pxDKL7JTnawm3cZGreVMx7iLWHNJ8sRhhvqduqZGA==";
    static String verified(String base,String proof) {
        try {
            if (base==null || base.length()>512 || proof==null || proof.length()>128) return null;
            java.security.Signature verifier=java.security.Signature.getInstance("SHA256withECDSA");
            verifier.initVerify(java.security.KeyFactory.getInstance("EC").generatePublic(
                new java.security.spec.X509EncodedKeySpec(java.util.Base64.getDecoder().decode(KEY))));
            verifier.update(base.getBytes(StandardCharsets.UTF_8));
            if (!verifier.verify(java.util.Base64.getDecoder().decode(proof))) return null;
            String route=base+"moqui/mr-finance/-/issues/report";
            return validRoute(route)?route:null;
        } catch(Exception invalid) { return null; }
    }
    private static String bundled(Context context) {
        String local=asset(context);
        if (local!=null) return local;
        try {
            android.content.Intent query=new android.content.Intent(ACTION);
            for (android.content.pm.ResolveInfo result : context.getPackageManager().queryIntentActivities(
                    query,android.content.pm.PackageManager.GET_META_DATA)) {
                android.os.Bundle info=result.activityInfo.metaData;
                if (info==null) continue;
                String route=verified(info.getString(ACTION),info.getString(ACTION+".signature"));
                if (route!=null) return route;
            }
        } catch(RuntimeException unavailable) { return null; }
        return null;
    }
}
// Process memory only. One destination per consent. No free-form event attributes.
final class Diagnostics {
    private static final long RETRY = 120000, SESSION = 1800000;
    private static final int LIMIT = 100;
    private final java.util.ArrayDeque<JSONObject> recent = new java.util.ArrayDeque<>();
    private org.json.JSONArray pending = new org.json.JSONArray();
    private long expires, last, generation;
    private String mode, destination;
    private boolean scheduled;
    private javax.net.ssl.HttpsURLConnection flight;
    private final java.util.Map<String,String> operations;
    private String delivery = "";

    Diagnostics() { this(java.util.Collections.<String,String>emptyMap()); }
    Diagnostics(java.util.Map<String,String> operations) { this.operations = operations; }
    static java.util.Map<String,String> table(String... pairs) {
        java.util.Map<String,String> out = new java.util.HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) out.put(pairs[i], pairs[i+1]);
        return java.util.Collections.unmodifiableMap(out);
    }
    String operation(String code) {
        String action = operations.get(code.substring(0,1));
        return action == null ? "ui.unknown" : action;
    }
    /** Keep the last delivery reason code while diagnostics are on. */
    synchronized void delivered(String reason) { if (active(IssueReport.now())) delivery = reason; }
    synchronized String delivery() { return active(IssueReport.now()) ? delivery : ""; }

    synchronized void stop() {
        generation++;
        expires = last = 0;
        recent.clear();
        pending = new org.json.JSONArray();
        mode = destination = null;
        delivery = "";
        scheduled = false;
        if (flight != null) flight.disconnect();
        flight = null;
    }
    synchronized long start(String kind, String route, long now) {
        stop();
        if (!("shared".equals(kind) || "once".equals(kind)) || !IssueReport.validRoute(route)) return -1;
        mode = kind;
        destination = route;
        expires = now + ("once".equals(kind) ? RETRY : SESSION);
        return generation;
    }
    synchronized void reports(boolean enabled,String route,long now) {
        stop();
        if (!enabled || !IssueReport.validRoute(route)) return;
        mode="report";
        destination=route;
        expires=Long.MAX_VALUE;
    }
    synchronized boolean matches(long token,String route,long now) {
        return token==generation && active(now) && destination.equals(route);
    }
    synchronized long version() { return generation; }
    synchronized void expire(long token) { if (generation == token) stop(); }
    synchronized boolean active(long now) {
        if (mode != null && now >= expires) stop();
        return mode != null;
    }
    synchronized String current(long now) { return active(now) ? mode : ""; }
    synchronized long record(String code, long now) {
        if (!active(now) || code == null || !code.matches("A(0[1-9]|1[0-6])|E0[1-4]|[RLW]0[012]|[FDSUI][0-9]{2}")) return -1;
        String action = "ui.control.activate", step = "input", outcome = "unknown";
        switch(code) {
        case "R00": case "R01": case "R02":
        case "L00": case "L01": case "L02":
        case "W00": case "W01": case "W02":
            action=code.startsWith("R")?"ui.report.submit":operation(code);
            if (!code.endsWith("0")) {
                step=code.startsWith("R")?"service":"data";
                outcome=code.endsWith("1")?"ok":"failed";
            }
            break;
        case "A02": action = "ui.navigation.change"; break;
        case "A13": action = "ui.service.request"; break;
        case "E01": case "E02": step = "ui"; outcome = "failed"; break;
        case "E03": case "E04": action = "ui.service.request"; step = "service"; outcome = "failed"; break;
        default:
            if (code.charAt(0) != 'A') {
                action = operation(code);
                switch (code.charAt(0)) {
                case 'S': step="service"; break;
                case 'D': step="data"; break;
                case 'U': step="ui"; break;
                case 'F': step="system"; break;
                default: step="input";
                }
                switch (code.substring(1)) {
                case "00": break;
                case "01": outcome="ok"; break;
                case "02": outcome="failed"; break;
                case "03": outcome="blocked"; break;
                case "04": outcome="timeout"; break;
                case "05": outcome="cancelled"; break;
                default: return -1;
                }
            }
        }
        try {
            JSONObject event = new JSONObject().put("action",action).put("step",step)
                .put("outcome",outcome).put("ms",last == 0 ? 0 : Math.min(60000,Math.max(0,now-last)));
            last=now;
            if (recent.size() == LIMIT) recent.removeFirst();
            recent.addLast(event);
            if ("shared".equals(mode) && pending.length()<LIMIT) {
                pending.put(event);
                if (!scheduled) { scheduled=true; return generation; }
            }
        } catch(Exception ignored) { stop(); }
        return -1;
    }
    synchronized long submission(String route,long now) {
        if (!active(now) || !"shared".equals(mode) || !destination.equals(route))return -1;
        IssueReport.trace("R00");
        return generation;
    }
    synchronized void receipt(long token,boolean accepted,long now) {
        if(token==generation && active(now))IssueReport.trace(accepted?"R01":"R02");
    }
    synchronized String snapshot(String route,long now) {
        if (!active(now) || !destination.equals(route) || recent.isEmpty()) return "";
        try { return new JSONObject().put("mode","report".equals(mode)?"once":mode).put("events",new org.json.JSONArray(recent)).toString(); }
        catch(Exception ignored) { return ""; }
    }
    synchronized boolean register(long token, javax.net.ssl.HttpsURLConnection connection) {
        if (token != generation || !active(IssueReport.now())) return false;
        flight=connection;
        return true;
    }
    void flush(long token) {
        String route;
        org.json.JSONArray batch;
        synchronized(this) {
            if (generation != token || !active(IssueReport.now()) || !"shared".equals(mode)) return;
            route=destination;
            batch=pending;
            pending=new org.json.JSONArray();
            scheduled=false;
        }
        try {
            String id=UUID.randomUUID().toString();
            JSONObject evidence=new JSONObject().put("mode","shared").put("events",batch);
            JSONObject packet=IssueReport.packet(route,"local.telemetry.v1").put("operationId",id).put("evidence",evidence);
            IssueReport.send(IssueReport.endpoint(route),packet.toString(),id,token);
        } catch(Exception ignored) { /* Never persist diagnostics on failure. */ }
        finally { synchronized(this) { if (token == generation) flight=null; } }
    }
}
