package org.moqui.finance.privatebooks;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.biometrics.*;
import android.os.*;
import android.security.keystore.*;
import android.util.AtomicFile;
import android.util.Base64;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.Arrays;
import javax.crypto.Cipher;
import org.json.*;

public final class FinanceActivity extends Activity {
    static final int INVITE=1, RESPONSE=2, IMPORT=3, INK=0xff242623, TEAL=0xff006c66, PAPER=0xfff6f5f2;
    static final String KEY="replica", PROVIDER="AndroidKeyStore";
    static final String[] PAGES={"Home","Accounts","Transactions","Cash flow","Budget"};
    LinearLayout root, body;
    AtomicFile desktop, replica;
    KeyStore store;
    JSONObject view;
    CancellationSignal prompt;
    final Handler timer=new Handler(Looper.getMainLooper());
    final Runnable lock=()->home("Locked");
    boolean visible;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        desktop=new AtomicFile(new File(getNoBackupFilesDir(),"desktop"));
        replica=new AtomicFile(new File(getNoBackupFilesDir(),"snapshot"));
        try {
            store=KeyStore.getInstance(PROVIDER);
            store.load(null);
            home("");
        } catch(Exception e) { finish(); }
    }

    @Override public void onStart() { super.onStart(); visible=true; }
    @Override public void onStop() {
        visible=false;
        home("");
        super.onStop();
    }
    @Override public void onUserInteraction() {
        super.onUserInteraction();
        if(view!=null) timeout();
    }
    void timeout() { timer.removeCallbacks(lock); timer.postDelayed(lock,60000); }
    int dp(int n) { return Math.round(n*getResources().getDisplayMetrics().density); }
    LinearLayout box(boolean horizontal) {
        LinearLayout v=new LinearLayout(this);
        v.setOrientation(horizontal?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }
    TextView label(LinearLayout parent,String value,int size,int color) {
        TextView t=new TextView(this);
        t.setText(value); t.setTextSize(size); t.setTextColor(color);
        t.setPadding(dp(6),dp(7),dp(6),dp(7));
        if(size>=19) t.setTypeface(Typeface.DEFAULT_BOLD);
        parent.addView(t);
        return t;
    }
    void rounded(View v,int color) {
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(color); bg.setCornerRadius(dp(17)); v.setBackground(bg);
    }
    void action(String title,Runnable run) {
        TextView t=label(body,title,16,Color.WHITE);
        t.setGravity(Gravity.CENTER); t.setMinHeight(dp(50));
        rounded(t,TEAL);
        ((LinearLayout.LayoutParams)t.getLayoutParams()).topMargin=dp(12);
        t.setOnClickListener(v->run.run());
    }
    void layout(String title) {
        root=box(false); root.setBackgroundColor(PAPER);
        root.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        root.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        root.setOnApplyWindowInsetsListener((v,w)->{
            Insets i=w.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(i.left,i.top,i.right,i.bottom); return w;
        });
        LinearLayout bar=box(true); bar.setPadding(dp(14),dp(10),dp(14),dp(6));
        ImageView icon=new ImageView(this); icon.setImageDrawable(getApplicationInfo().loadIcon(getPackageManager()));
        bar.addView(icon,dp(42),dp(42));
        label(bar,title,22,INK).setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        if(view!=null) label(bar,"Lock",16,TEAL).setOnClickListener(v->lock.run());
        root.addView(bar);
        ScrollView scroll=new ScrollView(this);
        body=box(false); body.setPadding(dp(14),dp(8),dp(14),dp(28));
        scroll.addView(body);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
    }
    void home(String note) {
        timer.removeCallbacks(lock);
        if(prompt!=null) { prompt.cancel(); prompt=null; }
        view=null;
        layout("Mr. Finance Private");
        if(!note.isEmpty()) label(body,note,15,0xff994924);
        if(!desktop.getBaseFile().exists()) {
            label(body,"Your books stay with you",26,INK);
            label(body,"1. Create your books on the desktop. Run invite and copy the invitation to this phone by USB.",16,INK);
            label(body,"2. Open the invitation. Compare the desktop fingerprint before you approve.",16,INK);
            label(body,"3. Return the phone certificate by USB. Run pair on the desktop. Compare the phone fingerprint.",16,INK);
            label(body,"Requires StrongBox and a strong biometric. This preview has no network access.",15,TEAL);
            action("Open invitation",()->pick(INVITE));
            return;
        }
        if(replica.getBaseFile().exists()) action("Unlock books",()->unlock(null));
        else label(body,"Waiting for your first snapshot",22,INK);
        label(body,"Run export on your desktop. Copy each encrypted snapshot here in order.",16,INK);
        action("Import snapshot",()->pick(IMPORT));
        action("Show pairing details",this::details);
        label(body,"Remove pairing",16,TEAL).setOnClickListener(v->new AlertDialog.Builder(this)
            .setMessage("Delete this phone’s key and local snapshot? You will need a new invitation.")
            .setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,i)->{
                try { store.deleteEntry(KEY); replica.delete(); desktop.delete(); home(""); }
                catch(Exception e){home("Could not remove key.");}
            }).show());
    }
    void pick(int op) {
        Intent i=new Intent(op==RESPONSE?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_LOCAL_ONLY,true);
        if(op==RESPONSE) i.setType("application/json").putExtra(Intent.EXTRA_TITLE,"phone.json");
        startActivityForResult(i,op);
    }
    static String b64(byte[] b) {return Base64.encodeToString(b,Base64.NO_WRAP);}
    static byte[] bytes(String s) {return Base64.decode(s,Base64.NO_WRAP);}
    static void save(AtomicFile file,byte[] data) throws Exception {
        FileOutputStream out=file.startWrite();
        try {out.write(data); file.finishWrite(out);}
        catch(Exception e){file.failWrite(out); throw e;}
    }
    @Override public void onActivityResult(int op,int code,Intent intent) {
        super.onActivityResult(op,code,intent);
        if(code!=RESULT_OK || intent==null || intent.getData()==null) return;
        try {
            if(!"content".equals(intent.getData().getScheme())) throw new IOException();
            if(op==RESPONSE) {
                JSONArray chain=new JSONArray();
                for(java.security.cert.Certificate c:store.getCertificateChain(KEY)) chain.put(b64(c.getEncoded()));
                try(OutputStream out=getContentResolver().openOutputStream(intent.getData(),"wt")){
                    out.write(new JSONObject().put("chain",chain).toString().getBytes(StandardCharsets.UTF_8));
                }
                details(); return;
            }
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            try(InputStream in=getContentResolver().openInputStream(intent.getData())) {
                byte[] buffer=new byte[16384];
                for(int n;(n=in.read(buffer))!=-1;) {
                    if(out.size()+n>(op==INVITE?4096:Packet.LIMIT)) throw new IOException();
                    out.write(buffer,0,n);
                }
            }
            if(op==IMPORT) {unlock(out.toByteArray());return;}
            JSONObject invite=new JSONObject(out.toString("UTF-8"));
            byte[] pub=bytes(invite.getString("desktop")), challenge=bytes(invite.getString("challenge"));
            if(challenge.length!=32 || desktop.getBaseFile().exists()) throw new IOException();
            KeyFactory.getInstance("EC").generatePublic(new java.security.spec.X509EncodedKeySpec(pub));
            new AlertDialog.Builder(this).setTitle("Match the desktop fingerprint")
                .setMessage(Packet.digest(pub)).setNegativeButton("Cancel",null)
                .setPositiveButton("Matches",(d,i)->enroll(pub,challenge)).show();
        } catch(Exception e){home("File unavailable or invalid. Check the transfer.");}
    }
    void enroll(byte[] pub,byte[] challenge) {
        try {
            if(getSystemService(BiometricManager.class).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)!=0)
                throw new GeneralSecurityException();
            KeyPairGenerator gen=KeyPairGenerator.getInstance("RSA",PROVIDER);
            gen.initialize(new KeyGenParameterSpec.Builder(KEY,KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(2048).setDigests(KeyProperties.DIGEST_SHA256)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP)
                .setUserAuthenticationRequired(true).setUserAuthenticationParameters(0,KeyProperties.AUTH_BIOMETRIC_STRONG)
                .setInvalidatedByBiometricEnrollment(true).setIsStrongBoxBacked(true)
                .setAttestationChallenge(challenge).build());
            gen.generateKeyPair();
            checkedKey(); save(desktop,pub); details();
        } catch(Exception e){home("Pairing stopped. Check StrongBox, biometric enrollment and hardware attestation.");}
    }
    PrivateKey checkedKey() throws Exception {
        PrivateKey key=(PrivateKey)store.getKey(KEY,null);
        KeyInfo info=KeyFactory.getInstance("RSA",PROVIDER).getKeySpec(key,KeyInfo.class);
        if(info.getSecurityLevel()!=KeyProperties.SECURITY_LEVEL_STRONGBOX || !info.isUserAuthenticationRequired()
            || !info.isUserAuthenticationRequirementEnforcedBySecureHardware()) throw new InvalidKeyException();
        return key;
    }
    void details() {
        try {
            layout("Pairing");
            label(body,"Phone fingerprint",20,INK);
            label(body,Packet.digest(store.getCertificate(KEY).getPublicKey().getEncoded()),16,TEAL);
            label(body,"Desktop fingerprint",20,INK);
            label(body,Packet.digest(desktop.readFully()),16,TEAL);
            action("Save phone certificate",()->pick(RESPONSE));
            action("Done",()->home(""));
        } catch(Exception e){home("Pairing unavailable. Remove pairing to start over.");}
    }
    void unlock(byte[] incoming) {
        try {
            byte[] pub=desktop.readFully();
            byte[] old=replica.getBaseFile().exists()?replica.readFully():null;
            Packet packet=new Packet(incoming==null?old:incoming,pub);
            if(incoming!=null) packet.follows(old,pub);
            Cipher rsa=Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
            rsa.init(Cipher.DECRYPT_MODE,checkedKey(),Packet.OAEP);
            CancellationSignal signal=new CancellationSignal(); prompt=signal;
            new BiometricPrompt.Builder(this).setTitle("Unlock private books")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setNegativeButton("Cancel",getMainExecutor(),(d,i)->signal.cancel()).build()
                .authenticate(new BiometricPrompt.CryptoObject(rsa),signal,getMainExecutor(),
                new BiometricPrompt.AuthenticationCallback(){
                    @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result){
                        if(!visible || prompt!=signal || signal.isCanceled()) return;
                        prompt=null;
                        try {
                            byte[] data=packet.open(result.getCryptoObject().getCipher());
                            try {view=new JSONObject(new String(data,StandardCharsets.UTF_8));}
                            finally {Arrays.fill(data,(byte)0);}
                            for(int i=1;i<PAGES.length;i++) {
                                JSONArray list=view.getJSONArray(PAGES[i]);
                                for(int j=0;j<list.length();j++)
                                    for(String k:new String[]{"name","value","detail"}) list.getJSONObject(j).getString(k);
                            }
                            view.getString("month"); view.getString("checked");
                            if(incoming!=null) save(replica,incoming);
                            timeout(); page(0,0);
                        } catch(Exception e){home("Could not unlock snapshot.");}
                    }
                });
        } catch(Exception e){home("Check the pairing, biometrics and snapshot order. No changes saved.");}
    }
    void page(int selected,int offset) {
        layout(selected==0?"Dashboard":PAGES[selected]);
        label(body,view.optString("month")+"  ·  Read only",16,TEAL);
        label(body,"Bank check  "+(view.optString("checked").isEmpty()?"Never":view.optString("checked")),13,INK);
        for(int p:new int[]{3,1,2,4}) {
            if(selected!=0 && p!=selected) continue;
            final int target=p;
            JSONArray list=view.optJSONArray(PAGES[p]);
            LinearLayout card=box(false);
            rounded(card,Color.WHITE); card.setPadding(dp(10),dp(9),dp(10),dp(12));
            body.addView(card); ((LinearLayout.LayoutParams)card.getLayoutParams()).topMargin=dp(12);
            label(card,PAGES[p]+"   ›",20,INK).setOnClickListener(v->page(target,0));
            if(list.length()==0) label(card,"No entries",15,INK);
            int end=Math.min(list.length(),offset+(selected==0?4:40));
            for(int j=offset;j<end;j++) {
                JSONObject r=list.optJSONObject(j);
                LinearLayout line=box(true); card.addView(line);
                label(line,r.optString("name"),16,INK).setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
                TextView amount=label(line,r.optString("value"),16,TEAL);
                amount.setMaxWidth(getResources().getDisplayMetrics().widthPixels/2);
                label(card,r.optString("detail"),13,0xff646866);
            }
            if(offset>0) action("Previous",()->page(target,offset-40));
            if(end<list.length()) action(selected==0?"View all":"Next",()->page(target,selected==0?0:end));
        }
        LinearLayout nav=box(true); nav.setBackgroundColor(Color.WHITE); root.addView(nav);
        for(int i=0;i<PAGES.length;i++) {
            final int target=i;
            TextView tab=label(nav,PAGES[i],12,i==selected?TEAL:INK);
            tab.setLayoutParams(new LinearLayout.LayoutParams(0,-2,i==2?1.45f:1));
            tab.setGravity(Gravity.CENTER); tab.setMinHeight(dp(56));
            tab.setOnClickListener(v->page(target,0));
        }
    }
}
