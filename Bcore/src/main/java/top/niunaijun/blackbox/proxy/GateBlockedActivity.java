package top.niunaijun.blackbox.proxy;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Patch 134: stable host-side error screen shown when the launch
 * gate blocks a clone. Runs in the host main process (no
 * android:process in the manifest), so it survives the guest
 * process being stopped and cannot restart-loop with it.
 * Programmatic UI only: no layout/resource dependency.
 */
public class GateBlockedActivity extends Activity {
    public static final String EXTRA_PACKAGE = "gate_package";
    public static final String EXTRA_REASON = "gate_reason";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String pkg = getIntent() == null ? null
                : getIntent().getStringExtra(EXTRA_PACKAGE);
        String reason = getIntent() == null ? null
                : getIntent().getStringExtra(EXTRA_REASON);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = (int) (24 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("CloneLab: clone blocked for safety");
        title.setTextSize(20);
        root.addView(title);

        TextView body = new TextView(this);
        body.setTextSize(15);
        body.setPadding(0, pad / 2, 0, pad / 2);
        body.setText("Identity hook check failed, so this clone was not "
                + "started. No real phone info was served to it.\n\n"
                + "App: " + (pkg == null ? "?" : pkg) + "\n"
                + "Failed: " + (reason == null ? "?" : reason) + "\n\n"
                + "Force stop CloneLab and retry once. If it repeats, "
                + "CloneLab needs an update for this Android version, "
                + "or the profile model is not in the device table "
                + "(choose a table model in profile settings). If the failed "
                + "name mentions NativePropertyHook, re-enable the "
                + "libc hook for this app in CloneLab settings.");
        root.addView(body);

        Button close = new Button(this);
        close.setText("Close");
        close.setOnClickListener(v -> finish());
        root.addView(close);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }
}
