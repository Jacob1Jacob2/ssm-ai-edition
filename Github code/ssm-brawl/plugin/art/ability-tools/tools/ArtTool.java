import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Ability tool textures for SSM AI Edition: the game's own tool, recoloured.
 *
 * The user's rule (2026-12-05): "do not change the amount of pixels only change the color of
 * existing ones to match the theme". So a texture is never drawn free-hand here. It starts as the
 * real tool (a "base", read from the game's own picture) and only says what colour each of that
 * tool's pixels becomes; a pixel outside the tool cannot be painted at all.
 *
 * art.txt:
 *   base axe < classic/iron_axe.png        the tool's shape and its own colours
 *   frame bow_pulling_0 < some.png         (after a base) another picture of the same tool that takes the same colours
 *   = A:444444 e:493615 ...                a letter for each of the base's colours; lowercase = the handle
 *
 *   @ id | base | Kit | Ability name
 *   map A:101010 B:FFFFFF                  every pixel of that colour of the base becomes this
 *   put 9,1:FF8A1E 10,1:FFF3A0             single pixels (they must be pixels of the tool)
 *   < some.png                             or: a finished picture, used as it is (the user's own two)
 *   mask: x,y x,y ...                      with "<": which of its pixels are the handle
 *
 * A handle pixel that is neither mapped nor put stays the handle, and is what a gold / ruby /
 * copper / crystal tool recolours. A tool with the Ability Upgrade is the whole picture tinted
 * diamond blue (<id>_diamond.png; it needs classic/diamond_<tool>.png beside art.txt).
 *
 * build <art.txt> <out folder>            -> <id>.png and <id>_<variant>.png for every texture (and frames)
 * pack <art.txt> <out.zip>                -> the same files and index.txt in one zip: what the plugin carries (resources/pack/ability-art.zip)
 * sheet <art.txt> <out.png> <cols> [id or kit..]
 * variants <art.txt> <out.png> [id..]
 * check <art.txt>                         -> counts, and that every texture has exactly its tool's pixels
 */
public class ArtTool {
    static final int N = 16;

    static class Base {
        String name;
        int[] px;
        Map<Character, Integer> letters = new LinkedHashMap<>();
        Map<Integer, Character> byColour = new HashMap<>();
        LinkedHashMap<String, int[]> frames = new LinkedHashMap<>();
    }

    static class Art {
        String id, tool, kit, name;
        int[] px = new int[N * N];
        boolean[] handle = new boolean[N * N];
        boolean own;                       // a finished picture of the user's
        byte[] ownBytes;
        Base base;
        LinkedHashMap<String, int[]> frames = new LinkedHashMap<>();
        BufferedImage image() { return image(px); }
        static BufferedImage image(int[] p) {
            BufferedImage img = new BufferedImage(N, N, BufferedImage.TYPE_INT_ARGB);
            img.setRGB(0, 0, N, N, p, 0, N);
            return img;
        }
    }

    static int[] load(Path file) throws Exception {
        BufferedImage src = ImageIO.read(file.toFile());
        if (src.getWidth() != N || src.getHeight() != N) throw new RuntimeException(file + " is not 16x16");
        int[] out = new int[N * N];
        for (int y = 0; y < N; y++) for (int x = 0; x < N; x++) out[y * N + x] = src.getRGB(x, y);
        return out;
    }

    static List<Art> parse(Path file) throws Exception {
        Map<String, Base> bases = new LinkedHashMap<>();
        List<Art> all = new ArrayList<>();
        Base base = null; Art cur = null; int lineNo = 0;
        Map<Character, Integer> map = null; List<int[]> puts = null;
        List<String> lines = new ArrayList<>(Files.readAllLines(file));
        lines.add("@end");
        for (String raw : lines) {
            lineNo++;
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            try {
                if (line.startsWith("@") || line.startsWith("base ")) {
                    if (cur != null && !cur.own) finish(cur, map, puts);
                    cur = null;
                }
                if (line.equals("@end")) break;
                if (line.startsWith("base ")) {
                    String[] p = line.substring(5).split("<");
                    base = new Base(); base.name = p[0].trim();
                    base.px = load(file.resolveSibling(p[1].trim()));
                    bases.put(base.name, base);
                } else if (line.startsWith("frame ")) {
                    String[] p = line.substring(6).split("<");
                    base.frames.put(p[0].trim(), load(file.resolveSibling(p[1].trim())));
                } else if (line.startsWith("=")) {
                    for (String t : line.substring(1).trim().split("\\s+")) {
                        int colour = 0xFF000000 | Integer.parseInt(t.substring(2), 16);
                        base.letters.put(t.charAt(0), colour);
                        base.byColour.put(colour, t.charAt(0));
                    }
                } else if (line.startsWith("@")) {
                    String[] p = line.substring(1).split("\\|");
                    cur = new Art(); cur.id = p[0].trim(); cur.tool = p[1].trim(); cur.kit = p[2].trim(); cur.name = p[3].trim();
                    cur.base = bases.get(cur.tool);
                    map = new HashMap<>(); puts = new ArrayList<>();
                    all.add(cur);
                } else if (line.startsWith("map ")) {
                    for (String t : line.substring(4).trim().split("\\s+")) {
                        if (!cur.base.letters.containsKey(t.charAt(0))) throw new RuntimeException("the " + cur.tool + " has no colour " + t.charAt(0));
                        map.put(t.charAt(0), 0xFF000000 | Integer.parseInt(t.substring(2), 16));
                    }
                } else if (line.startsWith("put ")) {
                    for (String t : line.substring(4).trim().split("\\s+")) {
                        String[] a = t.split("[,:]");
                        puts.add(new int[] {Integer.parseInt(a[0]), Integer.parseInt(a[1]), 0xFF000000 | Integer.parseInt(a[2], 16)});
                    }
                } else if (line.startsWith("<")) {
                    Path src = file.resolveSibling(line.substring(1).trim());
                    cur.own = true; cur.ownBytes = Files.readAllBytes(src);
                    int[] p = load(src);
                    // (a nearly clear pixel is clear and a nearly solid one solid, for the previews and the recoloured handles only: the file itself goes out untouched)
                    for (int i = 0; i < N * N; i++) { int a = p[i] >>> 24; cur.px[i] = a < 0x20 ? 0 : (a > 0xE0 ? (p[i] | 0xFF000000) : p[i]); }
                } else if (line.startsWith("mask:")) {
                    for (String t : line.substring(5).trim().split("\\s+")) {
                        String[] xy = t.split(",");
                        cur.handle[Integer.parseInt(xy[1]) * N + Integer.parseInt(xy[0])] = true;
                    }
                } else throw new RuntimeException("not understood: " + line);
            } catch (RuntimeException e) {
                throw new RuntimeException("line " + lineNo + (cur != null ? " (" + cur.id + ")" : "") + ": " + e.getMessage(), e);
            }
        }
        return all;
    }

    /** The base with this picture's colours: mapped by the base's own colour, then pixel by pixel. */
    static int[] colour(Base base, int[] src, Map<Character, Integer> map, boolean[] handle) {
        int[] out = new int[N * N];
        for (int i = 0; i < N * N; i++) {
            if ((src[i] >>> 24) == 0) continue;
            Character c = base.byColour.get(src[i] | 0xFF000000);
            if (c == null) throw new RuntimeException(base.name + " has a colour with no letter: " + Integer.toHexString(src[i]) + " at " + (i % N) + "," + (i / N));
            Integer to = map.get(c);
            out[i] = to != null ? to : (src[i] | 0xFF000000);
            if (handle != null) handle[i] = Character.isLowerCase(c) && to == null;
        }
        return out;
    }

    static void finish(Art art, Map<Character, Integer> map, List<int[]> puts) {
        if (art.base == null) throw new RuntimeException("no base called " + art.tool);
        art.px = colour(art.base, art.base.px, map, art.handle);
        for (int[] p : puts) {
            int i = p[1] * N + p[0];
            if ((art.base.px[i] >>> 24) == 0) throw new RuntimeException(p[0] + "," + p[1] + " is not a pixel of the " + art.tool);
            art.px[i] = p[2]; art.handle[i] = false;
        }
        for (Map.Entry<String, int[]> f : art.base.frames.entrySet())
            art.frames.put(f.getKey().replace(art.tool, art.id), colour(art.base, f.getValue(), map, null));
    }

    // ------------------------------------------------------------------ variants

    /** shadow, edge, middle, light of a handle made of something else. */
    static final Map<String, int[]> RAMPS = new LinkedHashMap<>();
    static {
        RAMPS.put("gold", new int[] {0xFF8A4B0C, 0xFFC98A14, 0xFFF4D03F, 0xFFFFF27A});
        RAMPS.put("ruby", new int[] {0xFF5E0A16, 0xFF9C1226, 0xFFE8203A, 0xFFFF6B7D});
        RAMPS.put("copper", new int[] {0xFF6B3423, 0xFF9C4E31, 0xFFD47B56, 0xFFF0A47C});
        RAMPS.put("crystal", new int[] {0xFF1B181A, 0xFF2F2A2D, 0xFF4D4649, 0xFF6B6266});
    }
    static int lum(int p) { return (((p >> 16) & 255) * 299 + ((p >> 8) & 255) * 587 + (p & 255) * 114) / 1000; }

    /** The handle in another material: each of its pixels by how bright it was. */
    static BufferedImage recolour(Art art, String variant) {
        int[] ramp = RAMPS.get(variant);
        BufferedImage img = art.image();
        for (int i = 0; i < N * N; i++) {
            if (!art.handle[i]) continue;
            int l = lum(art.px[i]);
            int c = l < 48 ? ramp[0] : l < 80 ? ramp[1] : l < 125 ? ramp[2] : ramp[3];
            img.setRGB(i % N, i / N, (art.px[i] & 0xFF000000) | (c & 0xFFFFFF));
        }
        return img;
    }

    // ------------------------------------------------------------------ the diamond upgrade

    /** The folder of art.txt: the game's own diamond tools are read from its classic\ folder. */
    static Path root;
    /**
     * Diamond blue by how bright it is, dark to light. Bluer than the classic diamond tool's own
     * blue-green (0x33EBCB), which turned a red or yellow picture olive and grey, not blue.
     */
    static final int[][] DIAMOND = {{0, 0x020A0C}, {34, 0x082C36}, {58, 0x0E4A5A}, {88, 0x15708A}, {120, 0x1E9AB8}, {149, 0x28BEDD}, {176, 0x3FDCF5}, {209, 0x8CECFB}, {255, 0xF0FDFF}};
    /**
     * How much of the diamond's colour goes into a pixel of the picture. Looked at on a sheet at
     * 0.55, 0.6 and 0.78: below 0.7 a warm picture goes grey and not blue. (-Dtint=0.6 to try another.)
     */
    static double TINT = Double.parseDouble(System.getProperty("tint", "0.78"));

    static int mix(int a, int b, double t) {
        int out = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            int x = (a >> shift) & 255, y = (b >> shift) & 255;
            out |= ((int) Math.round(x + (y - x) * t) & 255) << shift;
        }
        return out;
    }

    /** The diamond colour as bright as [l] (0..255). */
    static int diamondTone(int l) {
        for (int i = 1; i < DIAMOND.length; i++)
            if (l <= DIAMOND[i][0]) return mix(DIAMOND[i - 1][1], DIAMOND[i][1], (l - DIAMOND[i - 1][0]) / (double) (DIAMOND[i][0] - DIAMOND[i - 1][0]));
        return DIAMOND[DIAMOND.length - 1][1];
    }

    /**
     * The picture on a tool with the Ability Upgrade (the user, 2026-12-06: "instead of the tool
     * just being diamond make it also look like the normal item texture ... Just make it blue
     * tinted"): every pixel of the picture keeps its brightness and takes on the diamond's colour.
     * The handle is as on the game's diamond tool: the wood stays wood, and a sword's guard, which
     * is diamond there, is diamond blue here. The same pixels as the picture: none comes or goes.
     */
    static BufferedImage diamond(Art art) throws Exception {
        int[] own = load(root.resolve("classic/diamond_" + art.tool + ".png"));
        int[] iron = load(root.resolve("classic/iron_" + art.tool + ".png"));
        BufferedImage img = art.image();
        for (int i = 0; i < N * N; i++) {
            int p = art.px[i];
            if ((p >>> 24) == 0) continue;
            int c;
            if (!art.handle[i]) c = mix(p, diamondTone(lum(p)), TINT);
            // (a part of the handle that the game's diamond tool draws in diamond: as bright as it is there)
            else if ((own[i] >>> 24) != 0 && (own[i] & 0xFFFFFF) != (iron[i] & 0xFFFFFF)) c = diamondTone(lum(own[i]) + 20);
            else c = p;
            img.setRGB(i % N, i / N, (p & 0xFF000000) | (c & 0xFFFFFF));
        }
        return img;
    }
    static boolean upgradable(Art art) { return !art.tool.equals("bow"); }

    // ------------------------------------------------------------------ pictures

    static void paste(Graphics2D g, BufferedImage img, int ox, int oy, int scale, Color back) {
        g.setColor(back);
        g.fillRect(ox, oy, N * scale, N * scale);
        for (int y = 0; y < N; y++) for (int x = 0; x < N; x++) {
            int p = img.getRGB(x, y);
            if ((p >>> 24) == 0) continue;
            g.setColor(new Color(p, true));
            g.fillRect(ox + x * scale, oy + y * scale, scale, scale);
        }
    }

    static final Color SLOT = new Color(0x8B8B8B), PAGE = new Color(0x2B2B2B), HOTBAR = new Color(0x3A3A3A), INK = new Color(0xF0F0F0), DIM = new Color(0xB0B0B0);

    static void sheet(List<Art> arts, File out, int cols) throws Exception {
        int big = 10, small = 3, pad = 12, cellW = N * big + pad * 2, cellH = N * big + 58 + pad;
        int rows = (arts.size() + cols - 1) / cols;
        BufferedImage img = new BufferedImage(cols * cellW + pad, rows * cellH + pad, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(PAGE); g.fillRect(0, 0, img.getWidth(), img.getHeight());
        for (int i = 0; i < arts.size(); i++) {
            Art a = arts.get(i);
            int ox = pad + (i % cols) * cellW, oy = pad + (i / cols) * cellH;
            paste(g, a.image(), ox, oy, big, SLOT);
            // (the size of a hotbar slot at GUI scale 3, on the hotbar's own dark grey)
            paste(g, a.image(), ox + N * big - N * small, oy + N * big + 6, small, HOTBAR);
            g.setColor(INK); g.setFont(new Font("SansSerif", Font.BOLD, 13));
            g.drawString(a.name, ox, oy + N * big + 20);
            g.setColor(DIM); g.setFont(new Font("SansSerif", Font.PLAIN, 12));
            g.drawString(a.kit + " - " + a.tool, ox, oy + N * big + 38);
        }
        g.dispose();
        ImageIO.write(img, "png", out);
    }

    static void variants(List<Art> arts, File out) throws Exception {
        int big = 8, pad = 12, cell = N * big + pad;
        String[] names = {"Normal", "Weaker (gold)", "Buffed (ruby)", "Mystery (copper)", "Crystal", "Upgrade (diamond)"};
        String[] keys = {null, "gold", "ruby", "copper", "crystal", "diamond"};
        int left = 150, top = 34, rowH = cell + 6;
        BufferedImage img = new BufferedImage(left + names.length * cell + pad, top + arts.size() * rowH + pad, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(PAGE); g.fillRect(0, 0, img.getWidth(), img.getHeight());
        g.setFont(new Font("SansSerif", Font.BOLD, 13)); g.setColor(INK);
        for (int v = 0; v < names.length; v++) g.drawString(names[v], left + v * cell, 22);
        int r = 0;
        for (Art a : arts) {
            int oy = top + r * rowH;
            g.setColor(INK); g.setFont(new Font("SansSerif", Font.BOLD, 13));
            g.drawString(a.name, pad, oy + 24);
            g.setColor(DIM); g.setFont(new Font("SansSerif", Font.PLAIN, 12));
            g.drawString(a.kit, pad, oy + 44);
            for (int v = 0; v < keys.length; v++) {
                if ("diamond".equals(keys[v]) && !upgradable(a)) continue;
                paste(g, keys[v] == null ? a.image() : "diamond".equals(keys[v]) ? diamond(a) : recolour(a, keys[v]), left + v * cell, oy, big, SLOT);
                // (and at the size of a hotbar slot, in its corner)
                paste(g, keys[v] == null ? a.image() : "diamond".equals(keys[v]) ? diamond(a) : recolour(a, keys[v]), left + v * cell, oy, 2, HOTBAR);
            }
            r++;
        }
        g.dispose();
        ImageIO.write(img, "png", out);
    }

    static List<Art> pick(List<Art> all, String[] a, int from) {
        if (a.length <= from) return all;
        List<Art> out = new ArrayList<>();
        for (int i = from; i < a.length; i++) {
            String want = a[i]; boolean found = false;
            for (Art art : all) if (art.id.equals(want) || art.kit.equalsIgnoreCase(want) || art.tool.equals(want)) { out.add(art); found = true; }
            if (!found) throw new RuntimeException("no texture, kit or tool called " + want);
        }
        return out;
    }

    static void write(BufferedImage img, File f) throws Exception { ImageIO.write(img, "png", f); }
    static byte[] png(BufferedImage img) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    /** Every file of the set, by name: <id>.png, its four handle variants where it has a handle, its diamond one, a bow's pulled frames. */
    static Map<String, byte[]> files(List<Art> all) throws Exception {
        LinkedHashMap<String, byte[]> files = new LinkedHashMap<>();
        for (Art art : all) {
            // (the user's own pictures go out byte for byte)
            files.put(art.id + ".png", art.own ? art.ownBytes : png(art.image()));
            boolean any = false;
            for (boolean h : art.handle) any |= h;
            if (any) for (String v : RAMPS.keySet()) files.put(art.id + "_" + v + ".png", png(recolour(art, v)));
            if (upgradable(art)) files.put(art.id + "_diamond.png", png(diamond(art)));
            for (Map.Entry<String, int[]> f : art.frames.entrySet()) files.put(f.getKey() + ".png", png(Art.image(f.getValue())));
        }
        return files;
    }

    public static void main(String[] a) throws Exception {
        root = Paths.get(a[1]).toAbsolutePath().getParent();
        List<Art> all = parse(Paths.get(a[1]));
        switch (a[0]) {
            case "build" -> {
                File dir = new File(a[2]); dir.mkdirs();
                Map<String, byte[]> files = files(all);
                for (Map.Entry<String, byte[]> f : files.entrySet()) Files.write(new File(dir, f.getKey()).toPath(), f.getValue());
                System.out.println(all.size() + " textures, " + files.size() + " files written to " + dir);
            }
            case "pack" -> {
                // What the plugin carries: every picture, and index.txt ("id tool" a line, in the order of art.txt).
                // Sorted names and no times, so the same art makes the same file byte for byte.
                TreeMap<String, byte[]> files = new TreeMap<>(files(all));
                StringBuilder index = new StringBuilder();
                for (Art art : all) index.append(art.id).append(' ').append(art.tool).append('\n');
                files.put("index.txt", index.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(a[2]))) {
                    for (Map.Entry<String, byte[]> f : files.entrySet()) {
                        java.util.zip.ZipEntry entry = new java.util.zip.ZipEntry(f.getKey());
                        entry.setTime(0L);
                        zip.putNextEntry(entry); zip.write(f.getValue()); zip.closeEntry();
                    }
                }
                System.out.println(all.size() + " textures, " + files.size() + " files in " + a[2]);
            }
            case "sheet" -> { List<Art> p = pick(all, a, 4); sheet(p, new File(a[2]), Integer.parseInt(a[3])); System.out.println(p.size() + " on " + a[2]); }
            case "variants" -> { List<Art> p = pick(all, a, 3); variants(p, new File(a[2])); System.out.println(p.size() + " on " + a[2]); }
            case "check" -> {
                Map<String, Integer> byTool = new TreeMap<>();
                for (Art art : all) {
                    byTool.merge(art.tool, 1, Integer::sum);
                    if (art.own) { System.out.println(art.id + ": the user's own picture, used as it is"); continue; }
                    for (int i = 0; i < N * N; i++)
                        if (((art.px[i] >>> 24) == 0) != ((art.base.px[i] >>> 24) == 0)) throw new RuntimeException(art.id + " does not have the " + art.tool + "'s pixels at " + (i % N) + "," + (i / N));
                }
                System.out.println(all.size() + " textures, each with exactly its tool's pixels: " + byTool);
            }
            default -> throw new RuntimeException("build | pack | sheet | variants | check");
        }
    }
}
