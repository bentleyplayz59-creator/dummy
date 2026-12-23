package com.dummytemplate.placeholder;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

public class DummyLauncherActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Color.parseColor("#10141C"));
        int pad = (int) (24 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText(getApplicationInfo().loadLabel(getPackageManager()));
        title.setTextColor(Color.WHITE);
        title.setTextSize(24f);
        title.setGravity(Gravity.CENTER);

        TextView pkg = new TextView(this);
        pkg.setText(getPackageName());
        pkg.setTextColor(Color.parseColor("#8FA3BF"));
        pkg.setTextSize(14f);
        pkg.setGravity(Gravity.CENTER);
        pkg.setPadding(0, pad / 2, 0, 0);

        root.addView(title);
        root.addView(pkg);
        setContentView(root);
    }
}
