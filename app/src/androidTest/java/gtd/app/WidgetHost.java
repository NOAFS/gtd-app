// SPDX-License-Identifier: GPL-3.0-or-later
package gtd.app;

import android.app.Activity;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.os.Bundle;
import android.widget.FrameLayout;

/**
 * A home screen with only the Today widget, to touch the one of the release build. It runs without
 * that build, so it cannot use anything of it. It is in Java because this package does not bring
 * what Kotlin needs. Before: appwidget grantbind --package io.github.noafs.urdimbre.test --user 0
 */
public class WidgetHost extends Activity {
    private AppWidgetHost host;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        host = new AppWidgetHost(this, 2);
        host.deleteHost();
        AppWidgetManager manager = AppWidgetManager.getInstance(this);
        int id = host.allocateAppWidgetId();
        if (!manager.bindAppWidgetIdIfAllowed(id, new ComponentName("io.github.noafs.urdimbre", "gtd.app.TodayWidgetReceiver"))) {
            throw new IllegalStateException("It may not show widgets");
        }
        AppWidgetHostView view = host.createView(this, id, manager.getAppWidgetInfo(id));
        view.updateAppWidgetSize(null, 350, 600, 350, 600);
        FrameLayout screen = new FrameLayout(this);
        screen.setFitsSystemWindows(true);
        screen.addView(view);
        setContentView(screen);
    }

    @Override
    protected void onStart() {
        super.onStart();
        host.startListening();
    }

    @Override
    protected void onStop() {
        host.stopListening();
        super.onStop();
    }
}
