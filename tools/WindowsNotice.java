// SPDX-License-Identifier: GPL-3.0-or-later
import gtd.desktop.WindowsNotices;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.SystemTray;
import java.awt.Toolkit;
import java.awt.event.KeyEvent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Shows a reminder on Windows as the program does, leaves a picture of the list of notifications in windows-notice.png, and takes it away.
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
        notices.show("a", "Llamar al dentista", "Hora: 16:00", true);
        Thread.sleep(3_000);
        if (SystemTray.getSystemTray().getTrayIcons().length != 1) throw new IllegalStateException("There is no icon");
        // With "Do not disturb", as on the machines of GitHub, it does not pop up, but it waits in the list that Windows + N opens.
        var robot = new Robot();
        robot.keyPress(KeyEvent.VK_WINDOWS);
        robot.keyPress(KeyEvent.VK_N);
        robot.keyRelease(KeyEvent.VK_N);
        robot.keyRelease(KeyEvent.VK_WINDOWS);
        Thread.sleep(3_000);
        var screen = Toolkit.getDefaultToolkit().getScreenSize();
        var side = new Rectangle(screen.width - 440, 0, 440, screen.height);
        ImageIO.write(robot.createScreenCapture(side), "png", new File("windows-notice.png"));
        if (!isKept("Llamar al dentista")) throw new IllegalStateException("Windows has not received the reminder");
        notices.close();
        Thread.sleep(1_000);
        if (SystemTray.getSystemTray().getTrayIcons().length != 0) throw new IllegalStateException("The icon is still there");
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
