package com.airtv.launcher;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Pure-Java zero-dependency Local ADB client (AOSP adbd wire protocol on 127.0.0.1:5555).
 * Enables 1-click home-screen setup AND 1-click full rollback directly on the TV without a PC.
 */
public final class LocalAdb {

    private static final int CMD_CNXN = 0x4e584e43;
    private static final int CMD_AUTH = 0x48545541;
    private static final int CMD_OPEN = 0x4e45504f;
    private static final int CMD_OKAY = 0x59414b4f;
    private static final int CMD_WRTE = 0x45545257;
    private static final int CMD_CLSE = 0x45534c43;

    private static final int AUTH_TOKEN = 1;
    private static final int AUTH_SIGNATURE = 2;
    private static final int AUTH_RSAPUBLICKEY = 3;

    // Standard PKCS#1 v1.5 SHA-1 DigestInfo prefix used by AOSP adbd
    private static final byte[] SHA1_PREFIX = new byte[]{
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e,
            0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
    };

    private static final int[] CANDIDATE_PORTS = {5555, 5070};

    private static final List<String> KNOWN_STOCK_LAUNCHERS = Arrays.asList(
            "com.google.android.tvlauncher",
            "com.google.android.apps.tv.launcherx",
            "com.mitv.tvhome.atv",
            "com.xiaomi.tv.launcher",
            "com.tcl.cyberui",
            "com.sony.dtv.homelauncher",
            "com.hisense.tv.launcher",
            "com.droidlogic.mboxlauncher",
            "com.amlogic.launcher",
            "ru.sberdevices.starlauncher",
            "com.yandex.tv.home",
            "org.droidtv.nettvmarket",
            "com.tanix.launcher",
            "com.ugoos.launcher"
    );

    public static final class Result {
        public final boolean ok;
        public final String message;
        public final String output;

        public Result(boolean ok, String message, String output) {
            this.ok = ok;
            this.message = message;
            this.output = output;
        }
    }

    public interface Callback {
        void onComplete(Result result);
    }

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "airtv-local-adb");
        t.setDaemon(true);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private LocalAdb() {}

    /**
     * Checks whether AirTV Launcher is currently the system's active HOME activity.
     */
    public static boolean isAirTvDefaultHome(Context ctx) {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = ctx.getPackageManager().resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY);
            return ri != null && ri.activityInfo != null
                    && ctx.getPackageName().equals(ri.activityInfo.packageName);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Discovers installed stock/OEM TV launchers on this device (excluding AirTV & FallbackHome).
     */
    public static List<String> findStockLaunchers(Context ctx) {
        Set<String> found = new LinkedHashSet<>();
        PackageManager pm = ctx.getPackageManager();
        String self = ctx.getPackageName();

        Intent home = new Intent(Intent.ACTION_MAIN);
        home.addCategory(Intent.CATEGORY_HOME);
        List<ResolveInfo> list = pm.queryIntentActivities(home, PackageManager.MATCH_ALL);
        if (list != null) {
            for (ResolveInfo ri : list) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if (self.equals(pkg) || pkg.contains("FallbackHome")
                        || pkg.equals("com.android.tv.settings")
                        || pkg.equals("com.android.settings")) {
                    continue;
                }
                found.add(pkg);
            }
        }
        for (String known : KNOWN_STOCK_LAUNCHERS) {
            try {
                pm.getPackageInfo(known, 0);
                found.add(known);
            } catch (Exception ignored) {}
        }
        return new ArrayList<>(found);
    }

    /**
     * Resolves the exact current default HOME ComponentName (e.g. com.google.android.apps.tv.launcherx/.home.HomeActivity)
     * so rollback restores Google TV / Xiaomi / Sber / Yandex TV accurately without guessing .MainActivity.
     */
    public static String resolveCurrentHomeComponent(Context ctx) {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = ctx.getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            if (ri != null && ri.activityInfo != null
                    && !ctx.getPackageName().equals(ri.activityInfo.packageName)
                    && !ri.activityInfo.packageName.contains("FallbackHome")) {
                return ri.activityInfo.packageName + "/" + ri.activityInfo.name;
            }
        } catch (Exception ignored) {}
        return "";
    }

    /**
     * Sets AirTV Launcher as default Home and safely disables stock launchers,
     * saving exact previous HOME ComponentName and disabled packages for guaranteed 1-click rollback.
     */
    public static void activateAirTvAsHomeAsync(Context ctx, Prefs prefs, Callback cb) {
        final Context appCtx = ctx.getApplicationContext();
        EXEC.execute(() -> {
            String prevComponent = resolveCurrentHomeComponent(appCtx);
            if (!prevComponent.isEmpty()) {
                prefs.setStockHomeComponent(prevComponent);
            }
            List<String> stock = findStockLaunchers(appCtx);
            StringBuilder script = new StringBuilder();
            script.append("cmd package set-home-activity ")
                    .append(appCtx.getPackageName()).append("/.MainActivity; ")
                    .append("appops set ").append(appCtx.getPackageName())
                    .append(" REQUEST_INSTALL_PACKAGES allow 2>/dev/null || true; ")
                    .append("appops set ").append(appCtx.getPackageName())
                    .append(" ACCESS_RESTRICTED_SETTINGS allow 2>/dev/null || true; ");

            List<String> toDisable = new ArrayList<>();
            for (String pkg : stock) {
                script.append("pm disable-user --user 0 ").append(pkg).append("; ");
                toDisable.add(pkg);
            }

            Result res = runShellSync(appCtx, script.toString());
            if (res.ok) {
                if (!toDisable.isEmpty()) {
                    prefs.addDisabledLaunchers(toDisable);
                }
                MAIN.post(() -> cb.onComplete(new Result(true,
                        I18n.t("AirTV назначен домашним экраном. Штатный лаунчер безопасно отключён.",
                                "AirTV set as default Home. Stock launcher safely disabled."), res.output)));
            } else {
                MAIN.post(() -> cb.onComplete(res));
            }
        });
    }

    /**
     * 1-click safe rollback: re-enables all saved (or known) stock launchers
     * and restores the exact saved HOME ComponentName (or resolves the stock launcher's real HOME activity).
     */
    public static void rollbackToStockAsync(Context ctx, Prefs prefs, Callback cb) {
        final Context appCtx = ctx.getApplicationContext();
        EXEC.execute(() -> {
            Set<String> restoreSet = new LinkedHashSet<>(prefs.getDisabledLaunchers());
            restoreSet.addAll(findStockLaunchers(appCtx));
            String savedComp = prefs.getStockHomeComponent();

            StringBuilder script = new StringBuilder();
            String firstStock = null;
            for (String pkg : restoreSet) {
                if (firstStock == null) firstStock = pkg;
                script.append("pm enable ").append(pkg).append("; ");
            }
            if (!savedComp.isEmpty()) {
                script.append("cmd package set-home-activity \"").append(savedComp).append("\" 2>/dev/null || true; ");
            } else if (firstStock != null) {
                // Dynamically query the stock package's real HOME activity instead of guessing .MainActivity
                script.append("comp=$(cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME ")
                        .append(firstStock).append(" 2>/dev/null | tail -n 1); ")
                        .append("if [ -n \"$comp\" ] && echo \"$comp\" | grep -q '/'; then ")
                        .append("cmd package set-home-activity \"$comp\" 2>/dev/null || true; ")
                        .append("else cmd package set-home-activity ").append(firstStock).append("/").append(firstStock).append(".MainActivity 2>/dev/null || true; fi; ");
            }

            Result res = runShellSync(appCtx, script.toString());
            if (res.ok) {
                prefs.clearDisabledLaunchers();
                MAIN.post(() -> cb.onComplete(new Result(true,
                        I18n.t("Штатный лаунчер восстановлен. Сейчас откроется удаление AirTV.",
                                "Stock launcher restored. Opening AirTV uninstaller."), res.output)));
            } else {
                MAIN.post(() -> cb.onComplete(res));
            }
        });
    }

    /**
     * Enables AirTV's lightweight Accessibility key-intercept service in 1 click via Local ADB
     * so branded remote keys (Netflix / Prime / Mi / Color) can be captured and remapped cleanly.
     */
    public static void enableKeyServiceAsync(Context ctx, Callback cb) {
        final Context appCtx = ctx.getApplicationContext();
        EXEC.execute(() -> {
            String svc = appCtx.getPackageName() + "/" + HappToggleService.class.getName();
            String cmd = "cur=$(settings get secure enabled_accessibility_services); "
                    + "if [ \"$cur\" = \"null\" ] || [ -z \"$cur\" ]; then "
                    + "  settings put secure enabled_accessibility_services \"" + svc + "\"; "
                    + "elif echo \"$cur\" | grep -q \"" + appCtx.getPackageName() + "\"; then "
                    + "  true; "
                    + "else "
                    + "  settings put secure enabled_accessibility_services \"$cur:" + svc + "\"; "
                    + "fi; "
                    + "settings put secure accessibility_enabled 1";
            Result res = runShellSync(appCtx, cmd);
            if (res.ok) {
                MAIN.post(() -> cb.onComplete(new Result(true,
                        I18n.t("Служба кнопок пульта включена!", "Remote key service enabled!"), res.output)));
            } else {
                MAIN.post(() -> cb.onComplete(res));
            }
        });
    }

    /**
     * Enables AirTV's lightweight MediaSession listener in 1 click via Local ADB
     * so live track titles, album art, and play/pause/skip controls work on Android TV.
     */
    public static void enableMediaListenerAsync(Context ctx, Callback cb) {
        final Context appCtx = ctx.getApplicationContext();
        EXEC.execute(() -> {
            String svc = appCtx.getPackageName() + "/" + AirMediaListenerService.class.getName();
            String cmd = "cmd notification allow_listener \"" + svc + "\" 2>/dev/null || ("
                    + "cur=$(settings get secure enabled_notification_listeners); "
                    + "if [ \"$cur\" = \"null\" ] || [ -z \"$cur\" ]; then "
                    + "  settings put secure enabled_notification_listeners \"" + svc + "\"; "
                    + "elif echo \"$cur\" | grep -q \"" + appCtx.getPackageName() + "\"; then "
                    + "  true; "
                    + "else "
                    + "  settings put secure enabled_notification_listeners \"$cur:" + svc + "\"; "
                    + "fi)";
            Result res = runShellSync(appCtx, cmd);
            if (res.ok) {
                MAIN.post(() -> cb.onComplete(new Result(true,
                        I18n.t("Доступ к трекам и обложкам включён!", "Live media metadata access enabled!"), res.output)));
            } else {
                MAIN.post(() -> cb.onComplete(res));
            }
        });
    }

    public static void runPowerCommandAsync(Context ctx, String shellCmd, String okMsg, Callback cb) {
        final Context appCtx = ctx.getApplicationContext();
        EXEC.execute(() -> {
            Result res = runShellSync(appCtx, shellCmd);
            if (res.ok) {
                MAIN.post(() -> cb.onComplete(new Result(true, okMsg, res.output)));
            } else {
                MAIN.post(() -> cb.onComplete(res));
            }
        });
    }

    public static Result runShellSync(Context ctx, String shellCommand) {
        int port = findOpenLocalAdbPort();
        if (port < 0) {
            return new Result(false,
                    I18n.t("Локальный ADB на ТВ не отвечает. Включите «Отладку по USB / сети» в «Для разработчиков» или запустите AirTV-Manager.bat / AirTV-Manager.sh с ПК.",
                            "Local ADB did not respond. Enable USB/Network Debugging in Developer Options or run AirTV-Manager.bat / AirTV-Manager.sh from PC."),
                    "");
        }

        Socket sock = null;
        try {
            KeyPair kp = loadOrCreateKeyPair(ctx);
            sock = new Socket();
            sock.connect(new InetSocketAddress("127.0.0.1", port), 3000);
            sock.setSoTimeout(18000); // Enough time for user to click "Allow" on TV dialog

            OutputStream out = sock.getOutputStream();
            DataInputStream in = new DataInputStream(sock.getInputStream());

            // 1. Send CNXN
            sendPacket(out, CMD_CNXN, 0x01000000, 4096, "host::airtv\0".getBytes(StandardCharsets.UTF_8));

            boolean connected = false;
            boolean sentSig = false;
            while (!connected) {
                Packet p = readPacket(in);
                if (p.cmd == CMD_CNXN) {
                    connected = true;
                } else if (p.cmd == CMD_AUTH && p.arg0 == AUTH_TOKEN) {
                    if (!sentSig) {
                        byte[] sig = signToken(kp.getPrivate(), p.data);
                        sendPacket(out, CMD_AUTH, AUTH_SIGNATURE, 0, sig);
                        sentSig = true;
                    } else {
                        byte[] pub = encodeAdbPublicKey((RSAPublicKey) kp.getPublic());
                        sendPacket(out, CMD_AUTH, AUTH_RSAPUBLICKEY, 0, pub);
                    }
                } else {
                    return new Result(false, "Неожиданный ответ ADB: 0x" + Integer.toHexString(p.cmd), "");
                }
            }

            // 2. Open shell stream
            int localId = 1;
            byte[] dest = ("shell:" + shellCommand + "\0").getBytes(StandardCharsets.UTF_8);
            sendPacket(out, CMD_OPEN, localId, 0, dest);

            int remoteId = 0;
            StringBuilder output = new StringBuilder();
            sock.setSoTimeout(8000);

            while (true) {
                Packet p;
                try {
                    p = readPacket(in);
                } catch (EOFException eof) {
                    break;
                }
                if (p.cmd == CMD_OKAY) {
                    remoteId = p.arg0;
                } else if (p.cmd == CMD_WRTE) {
                    remoteId = p.arg0;
                    if (p.data.length > 0) {
                        output.append(new String(p.data, StandardCharsets.UTF_8));
                    }
                    sendPacket(out, CMD_OKAY, localId, remoteId, new byte[0]);
                } else if (p.cmd == CMD_CLSE) {
                    sendPacket(out, CMD_CLSE, localId, p.arg0, new byte[0]);
                    break;
                }
            }

            return new Result(true, "OK", output.toString().trim());
        } catch (Exception e) {
            return new Result(false,
                    "Не удалось подключиться по локальному ADB (" + e.getClass().getSimpleName() + "). Разрешите отладку на экране ТВ или используйте скрипт с ПК.",
                    "");
        } finally {
            if (sock != null) {
                try { sock.close(); } catch (Exception ignored) {}
            }
        }
    }

    private static int findOpenLocalAdbPort() {
        for (int port : CANDIDATE_PORTS) {
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress("127.0.0.1", port), 450);
                return port;
            } catch (Exception ignored) {}
        }
        return -1;
    }

    private static final class Packet {
        final int cmd, arg0, arg1;
        final byte[] data;

        Packet(int cmd, int arg0, int arg1, byte[] data) {
            this.cmd = cmd;
            this.arg0 = arg0;
            this.arg1 = arg1;
            this.data = data;
        }
    }

    private static void sendPacket(OutputStream out, int cmd, int arg0, int arg1, byte[] data) throws IOException {
        int sum = 0;
        for (byte b : data) sum += (b & 0xFF);
        ByteBuffer hdr = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        hdr.putInt(cmd);
        hdr.putInt(arg0);
        hdr.putInt(arg1);
        hdr.putInt(data.length);
        hdr.putInt(sum);
        hdr.putInt(cmd ^ 0xFFFFFFFF);
        out.write(hdr.array());
        if (data.length > 0) out.write(data);
        out.flush();
    }

    private static Packet readPacket(DataInputStream in) throws IOException {
        byte[] hdrBytes = new byte[24];
        in.readFully(hdrBytes);
        ByteBuffer hdr = ByteBuffer.wrap(hdrBytes).order(ByteOrder.LITTLE_ENDIAN);
        int cmd = hdr.getInt();
        int arg0 = hdr.getInt();
        int arg1 = hdr.getInt();
        int len = hdr.getInt();
        hdr.getInt(); // checksum
        hdr.getInt(); // magic
        byte[] payload = new byte[Math.max(0, Math.min(len, 1024 * 1024))];
        if (payload.length > 0) in.readFully(payload);
        return new Packet(cmd, arg0, arg1, payload);
    }

    private static KeyPair loadOrCreateKeyPair(Context ctx) throws Exception {
        Context dirCtx = ctx.createDeviceProtectedStorageContext();
        File privFile = new File(dirCtx.getFilesDir(), "airtv_adb_priv.der");
        File pubFile = new File(dirCtx.getFilesDir(), "airtv_adb_pub.der");
        if (privFile.exists() && pubFile.exists()) {
            try {
                byte[] privBytes = readAll(privFile);
                byte[] pubBytes = readAll(pubFile);
                KeyFactory kf = KeyFactory.getInstance("RSA");
                return new KeyPair(
                        kf.generatePublic(new X509EncodedKeySpec(pubBytes)),
                        kf.generatePrivate(new PKCS8EncodedKeySpec(privBytes)));
            } catch (Exception ignored) {}
        }
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair kp = kpg.generateKeyPair();
        writeAll(privFile, kp.getPrivate().getEncoded());
        writeAll(pubFile, kp.getPublic().getEncoded());
        return kp;
    }

    private static byte[] signToken(PrivateKey privateKey, byte[] token) throws Exception {
        byte[] digestInfo = new byte[SHA1_PREFIX.length + token.length];
        System.arraycopy(SHA1_PREFIX, 0, digestInfo, 0, SHA1_PREFIX.length);
        System.arraycopy(token, 0, digestInfo, SHA1_PREFIX.length, token.length);
        Signature sig = Signature.getInstance("NONEwithRSA");
        sig.initSign(privateKey);
        sig.update(digestInfo);
        return sig.sign();
    }

    /**
     * Encodes RSA-2048 public key into AOSP's 524-byte RSAPublicKey struct + base64.
     */
    private static byte[] encodeAdbPublicKey(RSAPublicKey pub) {
        final int words = 64; // 2048 bits / 32
        BigInteger n = pub.getModulus();
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        BigInteger r = BigInteger.ONE.shiftLeft(2048);
        BigInteger rr = r.multiply(r).mod(n);
        int n0inv = r32.subtract(n.modInverse(r32)).intValue();

        ByteBuffer buf = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN);
        buf.putInt(words);
        buf.putInt(n0inv);

        BigInteger rem = n;
        for (int i = 0; i < words; i++) {
            buf.putInt(rem.and(BigInteger.valueOf(0xFFFFFFFFL)).intValue());
            rem = rem.shiftRight(32);
        }
        rem = rr;
        for (int i = 0; i < words; i++) {
            buf.putInt(rem.and(BigInteger.valueOf(0xFFFFFFFFL)).intValue());
            rem = rem.shiftRight(32);
        }
        buf.putInt(pub.getPublicExponent().intValue());

        String b64 = Base64.encodeToString(buf.array(), Base64.NO_WRAP);
        return (b64 + " airtv@localhost\0").getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] readAll(File f) throws IOException {
        byte[] data = new byte[(int) f.length()];
        try (FileInputStream fis = new FileInputStream(f)) {
            int off = 0;
            while (off < data.length) {
                int r = fis.read(data, off, data.length - off);
                if (r < 0) break;
                off += r;
            }
        }
        return data;
    }

    private static void writeAll(File f, byte[] data) throws IOException {
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(data);
        }
    }
}
