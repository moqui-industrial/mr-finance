package org.moqui.finance;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.widget.*;
import java.net.URI;
import java.util.Locale;

/** Use the browser's own authentication, file picker and download handling. */
public final class FinanceActivity extends Activity {
    private static final int INK = 0xff252422;
    private SharedPreferences preferences;
    private EditText address;

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    static String origin(String input) {
        String value = input.trim();
        if (!value.contains("://")) value = "https://" + value;
        URI uri = URI.create(value);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null ||
                uri.getRawUserInfo() != null || uri.getPort() > 65535 || uri.getPort() == 0)
            throw new IllegalArgumentException();
        return "https://" + uri.getRawAuthority().toLowerCase(Locale.ROOT);
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        preferences = getSharedPreferences("finance", MODE_PRIVATE);
        ScrollView page = new ScrollView(this);
        page.setFillViewport(true);
        page.setBackgroundColor(0xfff6f5f3);
        LinearLayout panel = new LinearLayout(this);
        panel.setGravity(Gravity.CENTER);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(28),dp(64),dp(28),dp(56));
        page.addView(panel);
        ImageView icon = new ImageView(this);
        icon.setImageResource(getApplicationInfo().icon);
        panel.addView(icon, dp(88), dp(88));
        TextView title = new TextView(this);
        title.setText("Mr. Finance");
        title.setTextSize(34);
        title.setTextColor(INK);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        panel.addView(title);
        TextView hint = new TextView(this);
        hint.setText("Enter your MR Moqui server address. Check the address before signing in.");
        hint.setTextColor(INK);
        hint.setTextSize(16);
        hint.setPadding(0,dp(22),0,dp(16));
        panel.addView(hint);
        address = new EditText(this);
        address.setHint("https://your-server.example");
        address.setSingleLine(true);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setText(preferences.getString("origin",""));
        address.setOnEditorActionListener((v, id, event) -> { openFinance(); return true; });
        panel.addView(address);
        Button open = new Button(this);
        open.setText("Open dashboard");
        open.setAllCaps(false);
        open.setTextColor(0xffffffff);
        open.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xffc44516));
        open.setOnClickListener(v -> openFinance());
        panel.addView(open, -1, dp(60));
        setContentView(page);
        if (state == null && preferences.contains("origin")) openFinance();
    }

    private void openFinance() {
        try {
            String server = origin(address.getText().toString());
            address.setText(server);
            Intent launch = new Intent(Intent.ACTION_VIEW, Uri.parse(server + "/qapps/Finance/Overview"));
            Bundle options = new Bundle();
            options.putBinder("android.support.customtabs.extra.SESSION", null);
            options.putInt("android.support.customtabs.extra.TOOLBAR_COLOR", 0xfff6f5f3);
            launch.putExtras(options);
            startActivity(launch);
            preferences.edit().putString("origin", server).apply();
        } catch (IllegalArgumentException e) {
            address.setError("Enter an HTTPS server address without credentials.");
        } catch (ActivityNotFoundException e) {
            address.setError("Install a browser to open the secure sign-in screen.");
        }
    }
}
