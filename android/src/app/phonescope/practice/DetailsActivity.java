package app.phonescope.practice;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * A product card with a deliberate memory leak, for trying Phonescope's leak check.
 *
 * The classic mistake: the screen subscribes to an app-wide list of listeners and never unsubscribes.
 * The static list keeps the closed screen alive, and with it its 4 MB "photo", so every open-and-back
 * adds 4 MB that never comes back. With "leak" off the screen unsubscribes in onDestroy, as it should.
 */
public final class DetailsActivity extends Activity {
    /** App-wide "cart changed" listeners: lives as long as the app does */
    static final List<DetailsActivity> CART_LISTENERS = new ArrayList<>();
    private static final int PHOTO_BYTES = 4 * 1024 * 1024;

    private byte[] photo;
    private boolean leak;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        leak = getIntent().getBooleanExtra("leak", true);
        // A decoded photo: written through, so the memory is really taken, not just reserved
        photo = new byte[PHOTO_BYTES];
        for (int i = 0; i < photo.length; i += 512) photo[i] = (byte) i;
        CART_LISTENERS.add(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(48, 160, 48, 48);
        root.setBackgroundColor(Color.WHITE);
        TextView title = new TextView(this);
        title.setText(leak ? "Product card (leaks)" : "Product card (fixed)");
        title.setTextSize(22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Color.BLACK);
        root.addView(title);
        TextView text = new TextView(this);
        text.setText(leak
                ? "This screen forgets to unsubscribe, so it stays in memory after you go back: +4 MB every time.\n\nScreens kept: " + CART_LISTENERS.size()
                : "This screen unsubscribes when closed, so its memory is freed after you go back.");
        text.setTextSize(15);
        text.setTextColor(Color.DKGRAY);
        text.setPadding(0, 24, 0, 24);
        root.addView(text);
        Button back = new Button(this);
        back.setText("Back");
        back.setAllCaps(false);
        back.setOnClickListener(v -> finish());
        root.addView(back);
        setContentView(root);
        Log.i("PhonescopePractice", "Details opened, leak=" + leak + ", kept=" + CART_LISTENERS.size());
    }

    @Override
    protected void onDestroy() {
        if (!leak) CART_LISTENERS.remove(this);  // the fix: forgetting this line is the leak
        super.onDestroy();
    }
}
