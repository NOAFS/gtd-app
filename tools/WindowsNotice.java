// SPDX-License-Identifier: GPL-3.0-or-later
import gtd.desktop.WindowsNotices;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.SystemTray;
import java.awt.Toolkit;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * Shows a reminder on Windows as the program does, leaves a picture of the corner where it comes out in windows-notice.png, and takes it away.
 * Usage: java -cp "<jars of the program>/*" WindowsNotice.java
 */
public class WindowsNotice {
    public static void main(String[] arguments) throws Exception {
        var notices = new WindowsNotices();
        if (!notices.isPossible()) throw new IllegalStateException("Windows does not let it");
        notices.show("a", "Llamar al dentista", "Hora: 16:00", true);
        Thread.sleep(3_000);
        if (SystemTray.getSystemTray().getTrayIcons().length != 1) throw new IllegalStateException("There is no icon");
        var screen = Toolkit.getDefaultToolkit().getScreenSize();
        var corner = new Rectangle(screen.width - 440, screen.height - 330, 440, 330);
        ImageIO.write(new Robot().createScreenCapture(corner), "png", new File("windows-notice.png"));
        notices.close();
        Thread.sleep(1_000);
        if (SystemTray.getSystemTray().getTrayIcons().length != 0) throw new IllegalStateException("The icon is still there");
        System.out.println("ok: Windows shows the reminder, and the icon goes away");
        System.exit(0);
    }
}
