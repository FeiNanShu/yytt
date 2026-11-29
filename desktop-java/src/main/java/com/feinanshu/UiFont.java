package com.feinanshu;

import javafx.scene.text.Font;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * 思源黑体加载器。
 *
 * 查找顺序：classpath 里的 /fonts/*.otf（随包分发最优先）→ 本地缓存 ~/.duiyu-browser/fonts/ → 联网下载一次
 * → 系统里已安装的思源黑体 / Noto Sans CJK。四步都失败才退回系统里最接近的中文字体，并由界面提示。
 *
 * 注意：只用 Font.loadFont 注册，字体注册进 JavaFX 之后 WebView 的 CSS 里也能按字族名使用，
 * 所以桌面端控件和内嵌网页共用同一个 family。
 */
public final class UiFont {

    /** 用于界面上显示的字体名。 */
    public static final String DISPLAY_NAME = "思源黑体";

    private static final String PRIMARY = "SourceHanSansSC-Regular.otf";

    private static final String[] FILE_NAMES = {
        "SourceHanSansSC-Regular.otf",
        "NotoSansCJKsc-Regular.otf",
        "SourceHanSansCN-Regular.otf",
        "SourceHanSansSC-Medium.otf",
    };

    private static final String[] MIRRORS = {
        "https://cdn.jsdelivr.net/gh/adobe-fonts/source-han-sans@release/OTF/SimplifiedChinese/SourceHanSansSC-Regular.otf",
        "https://cdn.jsdelivr.net/gh/notofonts/noto-cjk@main/Sans/OTF/SimplifiedChinese/NotoSansCJKsc-Regular.otf",
        "https://raw.githubusercontent.com/notofonts/noto-cjk/main/Sans/OTF/SimplifiedChinese/NotoSansCJKsc-Regular.otf",
    };

    private static final long MIN_FONT_BYTES = 4L * 1024 * 1024;

    private static String family;
    private static String origin = "未加载";
    private static boolean ready;

    private UiFont() {
    }

    /** 在 Application.init() 里调用，一次即可。 */
    public static synchronized void prepare() {
        if (ready || family != null) {
            return;
        }
        Path dir = cacheDir();

        for (String name : FILE_NAMES) {
            if (loadResource("/fonts/" + name, "jar 内 " + name)) {
                return;
            }
        }
        for (String name : FILE_NAMES) {
            if (loadFile(dir.resolve(name), "本地缓存 " + name)) {
                return;
            }
        }
        Path target = dir.resolve(PRIMARY);
        long deadline = System.currentTimeMillis() + 45000L;
        for (String url : MIRRORS) {
            if (System.currentTimeMillis() > deadline) {
                break;
            }
            if (download(url, target) && loadFile(target, "联网下载 " + hostOf(url))) {
                return;
            }
        }
        for (String path : systemPaths()) {
            if (loadFile(Path.of(path), "系统字体 " + path)) {
                return;
            }
        }
    }

    /** 是否真的加载到了思源黑体（否则 uiFamily/webFamily 是系统回退的中文字体）。 */
    public static boolean ready() {
        return ready;
    }

    /** 加载到的字族名，未加载时为空。 */
    public static String family() {
        return family;
    }

    /** 给 JavaFX 的 -fx-font-family 用，单个字族名（带引号）。 */
    public static String uiFamily() {
        String f = ready ? family : fallbackUi();
        return quote(f);
    }

    /** 给内嵌网页 CSS 用，字族名列表（不带通用族，方便后面接页面原有字体列表）。 */
    public static String webFamily() {
        if (ready) {
            return quote(family) + "," + quote(platformCjk()) + "," + quote(altCjk());
        }
        return quote(platformCjk()) + "," + quote(altCjk()) + "," + quote(fallbackUi());
    }

    /** 来源说明，用于"关于"和启动提示。 */
    public static String info() {
        return ready ? (DISPLAY_NAME + "（" + origin + "）") : ("未加载" + DISPLAY_NAME + "（" + origin + "）");
    }

    /** 字体文件应该放的地方，提示用。 */
    public static String cacheHint() {
        return cacheDir().toString();
    }

    /** 桌面端统一 CSS 文件地址；写不出来时返回 null。 */
    public static String stylesheetUri() {
        String css = ""
            + ".root,.dialog-pane{-fx-font-family:" + uiFamily() + ";}\n"
            + ".label,.button,.toggle-button,.check-box,.radio-button,.text-field,.text-area,"
            + ".list-view,.list-cell,.menu-item,.context-menu,.tooltip,.combo-box-base,"
            + ".tab-pane,.titled-pane,.scroll-pane,.split-pane,.tree-view{-fx-font-family:" + uiFamily() + ";}\n"
            + ".dialog-pane .header-panel .label{-fx-font-size:14px;}\n";
        return writeCss("ui.css", css);
    }

    /** 内嵌网页的基础样式（用户样式表，页面自身样式仍可覆盖，真正的强制由注入脚本完成）。 */
    public static String pageStyleUri() {
        String css = "html,body{font-family:" + webFamily() + ",sans-serif;}\n";
        return writeCss("page.css", css);
    }

    /* ---------------- 加载 ---------------- */

    private static boolean loadResource(String path, String from) {
        try (InputStream in = UiFont.class.getResourceAsStream(path)) {
            if (in == null) {
                return false;
            }
            Font f = Font.loadFont(in, 13);
            return accept(f, from);
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean loadFile(Path p, String from) {
        try {
            if (p == null || !Files.isRegularFile(p)) {
                return false;
            }
            try (InputStream in = Files.newInputStream(p)) {
                Font f = Font.loadFont(in, 13);
                return accept(f, from);
            }
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean accept(Font f, String from) {
        if (f == null || f.getFamily() == null || f.getFamily().isEmpty()) {
            return false;
        }
        family = f.getFamily();
        origin = from;
        ready = true;
        return true;
    }

    private static boolean download(String url, Path target) {
        HttpURLConnection c = null;
        Path part = target.resolveSibling(target.getFileName() + ".part");
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(5000);
            c.setReadTimeout(20000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", "duiyu-browser/1.0 (+desktop-java)");
            c.setRequestProperty("Accept-Encoding", "identity");
            if (c.getResponseCode() != 200) {
                return false;
            }
            try (InputStream in = c.getInputStream(); OutputStream out = Files.newOutputStream(part)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
            }
            if (!looksLikeFont(part)) {
                Files.deleteIfExists(part);
                return false;
            }
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (Throwable t) {
            try {
                Files.deleteIfExists(part);
            } catch (Throwable ignored) {
            }
            return false;
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
    }

    private static boolean looksLikeFont(Path p) {
        try {
            if (Files.size(p) < MIN_FONT_BYTES) {
                return false;
            }
            try (InputStream in = Files.newInputStream(p)) {
                byte[] head = in.readNBytes(4);
                if (head.length < 4) {
                    return false;
                }
                String tag = new String(head, StandardCharsets.US_ASCII);
                return tag.startsWith("OTTO") || tag.startsWith("true") || tag.startsWith("ttcf")
                    || (head[0] == 0 && head[1] == 1 && head[2] == 0 && head[3] == 0);
            }
        } catch (Throwable t) {
            return false;
        }
    }

    private static String writeCss(String name, String css) {
        try {
            Path p = cacheDir().resolve(name);
            Files.write(p, css.getBytes(StandardCharsets.UTF_8));
            return p.toUri().toString();
        } catch (Throwable t) {
            return null;
        }
    }

    private static Path cacheDir() {
        File d = new File(DuiyuApp.dir(), "fonts");
        if (!d.exists()) {
            d.mkdirs();
        }
        return d.toPath();
    }

    private static List<String> systemPaths() {
        List<String> out = new ArrayList<>();
        String os = System.getProperty("os.name", "").toLowerCase();
        if (os.contains("win")) {
            String windir = System.getenv("WINDIR");
            if (windir == null || windir.isEmpty()) {
                windir = "C:\\Windows";
            }
            for (String n : FILE_NAMES) {
                out.add(windir + "\\Fonts\\" + n);
            }
        } else if (os.contains("mac")) {
            for (String n : FILE_NAMES) {
                out.add("/Library/Fonts/" + n);
                out.add("/System/Library/Fonts/" + n);
                out.add(System.getProperty("user.home") + "/Library/Fonts/" + n);
            }
        } else {
            for (String n : FILE_NAMES) {
                out.add("/usr/share/fonts/opentype/adobe/source-han-sans/" + n);
                out.add("/usr/share/fonts/opentype/source-han-sans/" + n);
                out.add("/usr/share/fonts/truetype/source-han-sans/" + n);
                out.add("/usr/share/fonts/opentype/noto/" + n);
                out.add("/usr/share/fonts/noto-cjk/" + n);
                out.add("/usr/local/share/fonts/" + n);
            }
        }
        return out;
    }

    private static String platformCjk() {
        String os = System.getProperty("os.name", "").toLowerCase();
        if (os.contains("mac")) {
            return "PingFang SC";
        }
        if (os.contains("win")) {
            return "Microsoft YaHei";
        }
        return "Noto Sans CJK SC";
    }

    private static String altCjk() {
        String os = System.getProperty("os.name", "").toLowerCase();
        if (os.contains("mac")) {
            return "Hiragino Sans GB";
        }
        if (os.contains("win")) {
            return "SimHei";
        }
        return "WenQuanYi Micro Hei";
    }

    private static String fallbackUi() {
        String os = System.getProperty("os.name", "").toLowerCase();
        if (os.contains("mac")) {
            return "PingFang SC";
        }
        if (os.contains("win")) {
            return "Microsoft YaHei UI";
        }
        return "Noto Sans CJK SC";
    }

    private static String quote(String s) {
        return "\"" + s.replace("\"", "") + "\"";
    }

    private static String hostOf(String url) {
        try {
            return new URL(url).getHost();
        } catch (Throwable t) {
            return "网络";
        }
    }
}
