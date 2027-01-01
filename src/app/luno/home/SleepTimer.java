package app.luno.home;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the TV off after a set time (Features > Sleep timer). An alarm wakes this receiver, which
 * sends the sleep key through the TV's adb. Turning the TV off by hand cancels it.
 */
public final class SleepTimer extends BroadcastReceiver {
    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("sleep", Context.MODE_PRIVATE);
    }

    private static PendingIntent alarm(Context c) {
        return PendingIntent.getBroadcast(c, 0, new Intent(c, SleepTimer.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** Starts the timer for this many minutes; 0 turns it off. */
    static void set(Context c, int minutes) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        am.cancel(alarm(c));
        if (minutes <= 0) {
            prefs(c).edit().remove("end").apply();
            return;
        }
        // Not the clock's time: that can jump, as when the TV gets the right time after turning on.
        long end = SystemClock.elapsedRealtime() + minutes * 60_000L;
        am.setExact(AlarmManager.ELAPSED_REALTIME, end, alarm(c));
        prefs(c).edit().putLong("end", end).putLong("set", SystemClock.uptimeMillis()).apply();
    }

    /** Whole minutes left (rounded up), or 0 when the timer is off. */
    static int minutesLeft(Context c) {
        long left = prefs(c).getLong("end", 0) - SystemClock.elapsedRealtime();
        return left <= 0 ? 0 : (int) ((left + 59_999) / 60_000);
    }

    /** Home starts: a timer the TV was turned off under, while Luno wasn't running, is over. */
    static void cancelIfTurnedOff(Context c) {
        if (minutesLeft(c) == 0) return;
        Context app = c.getApplicationContext();
        new Thread(() -> {
            try { if (turnedOffSince(app)) set(app, 0); } catch (Exception ignored) { }
        }, "sleep-check").start();
    }

    /** The TV was turned off after the timer was set. */
    private static boolean turnedOffSince(Context app) throws Exception {
        Matcher off = Pattern.compile("mLast\\w*SleepTime=(\\d+)").matcher(LocalAdb.background(app, "dumpsys power", false));
        long set = prefs(app).getLong("set", Long.MAX_VALUE); // none: set by an older Luno
        return off.find() && Long.parseLong(off.group(1)) >= set;
    }

    @Override
    public void onReceive(Context c, Intent i) {
        prefs(c).edit().remove("end").apply();
        PendingResult result = goAsync();
        Context app = c.getApplicationContext();
        new Thread(() -> {
            try {
                // Turned off by hand since, while Luno wasn't running to cancel this: leave it on now.
                if (!turnedOffSince(app)) LocalAdb.background(app, "input keyevent KEYCODE_SLEEP", false);
            } catch (Exception ignored) { }
            result.finish();
        }, "sleep").start();
    }
}
