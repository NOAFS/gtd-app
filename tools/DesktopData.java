// SPDX-License-Identifier: GPL-3.0-or-later
import gtd.desktop.DataKey;
import gtd.desktop.EncryptedDriver;
import gtd.desktop.Home;
import java.io.File;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

/**
 * Says what has ever been captured in the program for the computer, for the tests, while it is open or not.
 * Usage: java -cp '<jars of the program>/*' DesktopData.java <folder of the data> [password]
 */
public class DesktopData {
    public static void main(String[] arguments) throws Exception {
        var home = new Home(new File(arguments[0]));
        var key = new DataKey(home).open(arguments.length > 1 ? arguments[1] : null);
        if (key == null) throw new IllegalArgumentException("That password does not open the data");
        var out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
        try (var db = new EncryptedDriver(key).open(new File(home.getData(), "urdimbre.db").getPath());
             var rows = db.prepare("SELECT body FROM change WHERE kind = 'capture'")) {
            while (rows.step()) out.println(rows.getText(0));
        }
    }
}
