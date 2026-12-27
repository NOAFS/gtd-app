// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;

/** What the fake game tells. A real one also has to check who calls, as the document says. */
public class FakeGameProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        // As a game that fails while it answers.
        if (FakeGameActivity.memory(getContext()).getBoolean("closes", false)) Process.killProcess(Process.myPid());
        try {
            FakeGame game = FakeGameActivity.game(getContext());
            return game.state(extras, "{\"format\":\"urdimbre game state 1\",\"hero\":{\"name\":\"Ana\",\"level\":3},\"village\":{\"buildings\":4}}");
        } catch (Exception e) {
            return null;
        }
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) { return null; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] args) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { return 0; }
}
