// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app;

import android.app.Activity;
import android.content.ContentProviderClient;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.widget.TextView;

/**
 * A game that connects with the release build from its own package, to try it on a virtual phone.
 * It does what the extra "do" says, pair, read or close, and writes on the screen what came of it.
 */
public class FakeGameActivity extends Activity {
    static SharedPreferences memory(Context context) { return context.getSharedPreferences("game", MODE_PRIVATE); }

    static FakeGame game(Context context) {
        FakeGame game = new FakeGame((method, extras) -> {
            try (ContentProviderClient client = context.getContentResolver().acquireUnstableContentProviderClient(Uri.parse("content://io.github.noafs.urdimbre.game"))) {
                if (client != null) return client.call(method, null, extras);
            } catch (Exception e) {
                // The same as if it were not there.
            }
            Bundle none = new Bundle();
            none.putString("error", "no door");
            return none;
        });
        String keys = memory(context).getString("keys", null);
        if (keys != null) game.useKeys(keys);
        return game;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView text = new TextView(this);
        text.setFitsSystemWindows(true);
        text.setTextSize(20);
        setContentView(text);
        String what = String.valueOf(getIntent().getStringExtra("do"));
        memory(this).edit().putBoolean("closes", what.equals("close")).commit();
        new Thread(() -> {
            String result;
            try {
                FakeGame game = game(this);
                if (what.equals("pair")) {
                    result = "Code " + game.pair();
                    if (result.matches("Code \\d{6}")) memory(this).edit().putString("keys", game.keys()).commit();
                } else {
                    result = game.status() + ": " + game.days(2);
                }
            } catch (Exception e) {
                result = "Failed: " + e;
            }
            String shown = result;
            runOnUiThread(() -> text.setText(shown));
        }).start();
    }
}
