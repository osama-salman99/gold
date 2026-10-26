package work.osmosis.gold.read;

import java.io.File;
import javax.imageio.ImageIO;

/** Debug aid: prints the glyphs the current-design locator finds in pictures given on the command line. */
public final class LayoutDump {
    public static void main(String[] args) throws Exception {
        int width = Integer.getInteger("width", 0);
        for (String a : args) {
            java.awt.image.BufferedImage bi = ImageIO.read(new File(a));
            if (width > 0) {
                bi = TemplateBuilder.scale(bi, width);
            }
            if (System.getProperty("save") != null) {
                ImageIO.write(bi, "png", new File(System.getProperty("save")));
            }
            Img im = new Img(bi);
            System.out.println(a + " " + im.w + "x" + im.h);
            ModernLayout.Found f = ModernLayout.find(im);
            if (f == null) {
                LegacyLayout.Found lf = LegacyLayout.find(im);
                if (lf == null) {
                    System.out.println("  neither design");
                    continue;
                }
                for (LegacyLayout.Row r : lf.rows()) {
                    System.out.println("  wrow " + r.y0() + "-" + r.y1() + " " + r.glyphs().size() + " cells " + (LegacyReader.cells(r.glyphs()) != null) + " " + r.glyphs());
                }
                System.out.println("  wdate " + lf.dateLine().glyphs());
                System.out.println("  date pattern at " + java.util.Arrays.toString(Parse.find(lf.dateLine().glyphs(), Parse.DMY))
                        + " time pattern at " + java.util.Arrays.toString(Parse.find(lf.dateLine().glyphs(), "dd:dd")));
                continue;
            }
            for (ModernLayout.Row r : f.rows()) {
                System.out.println("  row " + r.y0() + "-" + r.y1() + " " + r.glyphs());
            }
            System.out.println("  date " + f.dateLine().glyphs());
            System.out.println("  date pattern at " + java.util.Arrays.toString(Parse.find(f.dateLine().glyphs(), "dddd-dd-dd"))
                    + " time pattern at " + java.util.Arrays.toString(Parse.find(f.dateLine().glyphs(), "dd:dd")));
        }
    }
}
