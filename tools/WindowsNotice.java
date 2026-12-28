// SPDX-License-Identifier: GPL-3.0-or-later
import gtd.desktop.WindowsNotices;
import java.awt.Frame;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.SystemTray;
import java.awt.Taskbar;
import java.awt.Toolkit;
import java.awt.event.KeyEvent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.JFrame;

/**
 * Shows a reminder on Windows as the program does, leaves pictures of it in windows-notice.png and of the list of
 * notifications in windows-list.png, and takes it away.
 * Usage: java -cp "<jars of the program>/*" WindowsNotice.java
 */
public class WindowsNotice {
    public static void main(String[] arguments) {
        try {
            check();
            System.out.println("ok: Windows receives the reminder, and the icon goes away");
            System.exit(0);
        } catch (Exception e) {
            // The icon would keep it running.
            e.printStackTrace();
            System.exit(1);
        }
    }

    private static void check() throws Exception {
        var notices = new WindowsNotices();
        if (!notices.isPossible()) throw new IllegalStateException("Windows does not let it");
        // The machines of GitHub have "Do not disturb", whose button is the first one of the list of notifications.
        var robot = new Robot();
        list(robot);
        press(robot, KeyEvent.VK_SPACE);
        press(robot, KeyEvent.VK_ESCAPE);
        Thread.sleep(1_000);
        var window = new JFrame("Urdimbre");
        window.setSize(400, 300);
        window.setVisible(true);
        Thread.sleep(2_000);
        window.setExtendedState(Frame.ICONIFIED);
        Thread.sleep(2_000);
        System.out.println("minimised: " + (window.getState() == Frame.ICONIFIED) + ", active: " + window.isActive()
            + ", can call: " + Taskbar.getTaskbar().isSupported(Taskbar.Feature.USER_ATTENTION_WINDOW));
        notices.show("a", "Llamar al dentista", "Hora: 16:00", true);
        Thread.sleep(3_000);
        if (SystemTray.getSystemTray().getTrayIcons().length != 1) throw new IllegalStateException("There is no icon");
        photograph(robot, "windows-notice.png");
        Thread.sleep(10_000);
        list(robot);
        photograph(robot, "windows-list.png");
        press(robot, KeyEvent.VK_ESCAPE);
        if (!isKept("Llamar al dentista")) throw new IllegalStateException("Windows has not received the reminder");
        notices.close();
        Thread.sleep(1_000);
        if (SystemTray.getSystemTray().getTrayIcons().length != 0) throw new IllegalStateException("The icon is still there");
    }

    private static void list(Robot robot) throws Exception {
        press(robot, KeyEvent.VK_WINDOWS, KeyEvent.VK_N);
        Thread.sleep(3_000);
    }

    private static void press(Robot robot, int... keys) {
        for (var key : keys) robot.keyPress(key);
        for (var key : keys) robot.keyRelease(key);
        robot.delay(500);
    }

    /** The corner of the notifications. */
    private static void photograph(Robot robot, String name) throws Exception {
        var screen = Toolkit.getDefaultToolkit().getScreenSize();
        var corner = new Rectangle(screen.width - 440, screen.height - 480, 440, 480);
        ImageIO.write(robot.createScreenCapture(corner), "png", new File(name));
    }

    /** Whether Windows has a notification with this text among those it keeps. */
    private static boolean isKept(String text) throws Exception {
        var folder = Path.of(System.getenv("LOCALAPPDATA"), "Microsoft", "Windows", "Notifications");
        for (var name : List.of("wpndatabase.db", "wpndatabase.db-wal")) {
            var file = folder.resolve(name);
            if (Files.exists(file) && new String(Files.readAllBytes(file), StandardCharsets.UTF_8).contains(text)) return true;
        }
        return false;
    }
}
