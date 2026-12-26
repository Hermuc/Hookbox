package com.hookbox.xposed.jishang;

import android.app.Activity;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import org.json.JSONArray;
import org.json.JSONObject;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 极赏星球自动兑换 - Vector/LSPosed 模块（Android 16 / 支付宝 10.8.10.3330）。
 *
 * 流程：hook HttpUrlRequest 抓会话头 → Application.onCreate 后跑当日兑换
 * （只跑今天还没处理完的码，逐码调 App 自己的 SecurityGuard 签名 → POST mgw）→ 通知。
 *
 * 冷启动由 `service.d/jishang-daily.sh` 两步拉起：先首页（抓 x-bs-apt 等）→ 再 deeplink
 * 进极赏星球（抓 cookie），四头齐后模块才跑兑换。
 */
public final class JishangHook {
    private static final String TAG = "JishangHook";
    private static final String ALIPAY_PKG = "com.eg.android.AlipayGphone";

    private JishangHook() {}

    private static final String[] CODES = {
            "天天领好礼", "小黑盒12月促销", "steam", "steam666", "steam888", "steam省省省",
            "steam白嫖", "keylol", "极赏引力", "biubiu免费加速Steam", "极赏星球12",
            "匹歪就是便宜", "游民星空666", "风灵月影666", "STEAMCICI刺穿高价",
            "fhyx666", "果娘发财红包拿来",
    };

    private static final String MGW_URL = "https://mgw.alipay.com/mgw.htm";
    private static final String OP_UNIFIED = "alipay.apshopcenter.rewards.mobilegw.withauth.unifiedservice";
    private static final String SVC_REDEEM = "alipay.rewards.redeem.code.apply";
    private static final String CLIENT_VERSION = "10.8.10.3330";
    private static final String OS_NAME = "Android";
    private static final String OS_VERSION = "16";

    private static final String ST_SUCCESS = "SUCCESS";
    private static final String ST_ALREADY = "ALREADY_TODAY";
    private static final String ST_BLOCKED = "BLOCKED";
    private static final String ST_INVALID = "INVALID_CODE";
    private static final String ST_BUSY = "BUSY";
    private static final String ST_EMPTY = "EMPTY";
    private static final String ST_UNKNOWN = "UNKNOWN";

    /** 已观察到的头（小写 key -> 最新值）。 */
    private static final Map<String, String> SEEN = new HashMap<>();
    private static final Map<String, String> LAST_SHA = new HashMap<>();
    private static volatile boolean JOB_RUNNING = false;
    /** 支付宝应用 context（用于读写 files/jishang 缓存）。 */
    private static volatile Context APP_CTX;
    private static volatile boolean CACHE_LOADED = false;

    /** GUI 命令广播（有序广播回传结果，见 registerCmdReceiver）。 */
    private static final String CMD_ACTION = "com.hookbox.xposed.CMD";
    private static volatile boolean CMD_REGISTERED = false;
    /** 最近一次通知标题/正文（GUI「日志」页展示用）。 */
    private static volatile String LAST_NOTIFY = "";

    /** x-bs-apt 是稳定值（实测多次同 sha），deeplink 冷启动进程不一定带它，
     *  故抓到即落盘，冷启动时预载进 SEEN，避免 sessionReady 永远等不齐。 */
    private static File xbsFile(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "jishang");
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, "xbsapt.txt");
    }

    private static void saveXbsApt(Context ctx, String v) {
        if (ctx == null || v == null || v.isEmpty()) return;
        try {
            FileOutputStream fos = new FileOutputStream(xbsFile(ctx));
            fos.write(v.getBytes(StandardCharsets.UTF_8));
            fos.close();
        } catch (Throwable ignored) {
        }
    }

    private static void loadSessionCache(Context ctx) {
        if (ctx == null) return;
        synchronized (JishangHook.class) {
            if (CACHE_LOADED) return;
            CACHE_LOADED = true;
            try {
                File f = xbsFile(ctx);
                if (f.exists() && SEEN.get("x-bs-apt") == null) {
                    byte[] b = new byte[(int) f.length()];
                    java.io.FileInputStream fis = new java.io.FileInputStream(f);
                    int n = fis.read(b);
                    fis.close();
                    if (n > 0) {
                        String v = new String(b, 0, n, StandardCharsets.UTF_8).trim();
                        if (!v.isEmpty()) SEEN.put("x-bs-apt", v);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
    }

    /** 由统一入口按 packageName 路由调用；仅处理支付宝主进程。 */
    public static void install(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || !ALIPAY_PKG.equals(lpparam.packageName)) return;
        if (!ALIPAY_PKG.equals(lpparam.processName)) return; // 只挂主进程
        XposedBridge.log(TAG + ": loaded main process");

        try {
            Class<?> reqCls = XposedHelpers.findClass(
                    "com.alipay.mobile.common.transport.http.HttpUrlRequest", lpparam.classLoader);
            XposedBridge.hookAllMethods(reqCls, "addHeader", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        Object[] a = param.args;
                        if (a == null || a.length == 0 || a[0] == null) return;
                        if (a.length >= 2 && a[0] instanceof String && a[1] instanceof String) {
                            observe((String) a[0], (String) a[1], "addHeader2");
                        } else {
                            Object n = XposedHelpers.callMethod(a[0], "getName");
                            Object v = XposedHelpers.callMethod(a[0], "getValue");
                            observe(n == null ? null : n.toString(),
                                    v == null ? "" : v.toString(), "addHeaderH");
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
            XposedBridge.hookAllMethods(reqCls, "getHeaders", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Object res = param.getResult();
                        if (res instanceof Iterable) {
                            for (Object h : (Iterable<?>) res) {
                                if (h == null) continue;
                                Object n = XposedHelpers.callMethod(h, "getName");
                                Object v = XposedHelpers.callMethod(h, "getValue");
                                observe(n == null ? null : n.toString(),
                                        v == null ? "" : v.toString(), "getHeaders");
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
            XposedBridge.log(TAG + ": hooked HttpUrlRequest addHeader/getHeaders");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hook setup failed: " + t);
        }

        // 支付宝主进程启动后 6s，跑当日兑换（幂等：今天已处理完的码不再请求）。
        // 注意：不能用 Handler(Looper.getMainLooper()).postDelayed —— 实测启动时主线程
        // 繁忙，回调被拖到 4 分钟后才执行（2026-12-26 00:01:43 → 00:05:59）。改后台线程 sleep。
        try {
        XposedBridge.hookAllMethods(Application.class, "onCreate", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                final Context ctx = (Application) param.thisObject;
                APP_CTX = ctx;
                loadSessionCache(ctx);
                registerCmdReceiver(ctx);
                XposedBridge.log(TAG + ": app onCreate, schedule daily job");
                if (JOB_RUNNING) {
                    XposedBridge.log(TAG + ": daily job already running");
                    return;
                }
                JOB_RUNNING = true;
                Thread t = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            Thread.sleep(6000);
                            dailyJob(ctx);
                        } catch (InterruptedException ignored) {
                        } finally {
                            JOB_RUNNING = false;
                        }
                    }
                }, "JishangDaily");
                t.setDaemon(true);
                t.start();
            }
        });
            XposedBridge.log(TAG + ": hooked Application.onCreate");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": Application hook failed: " + t);
        }
    }

    // ===================== 会话头抓取 =====================

    private static void observe(String k, String v, String where) {
        if (k == null) return;
        String kl = k.toLowerCase(Locale.US);
        if (!(kl.contains("miniwua") || kl.contains("x-bs") || kl.contains("authorization")
                || kl.contains("cookie"))) {
            return;
        }
        String val = v == null ? "" : v;
        // 有效性过滤：authorization 必须是 x-sid 令牌；cookie 必须含 ALIPAYJSESSIONID
        // （否则会被无关请求的 authorization/cookie 覆盖）。
        if ("authorization".equals(kl) && !val.startsWith("x-sid ")) return;
        if ("cookie".equals(kl) && !val.contains("ALIPAYJSESSIONID")) return;
        String sha = sha8(val);
        synchronized (JishangHook.class) {
            if (sha.equals(LAST_SHA.get(kl))) return;
            LAST_SHA.put(kl, sha);
            SEEN.put(kl, val);
        }
        if ("x-bs-apt".equals(kl)) saveXbsApt(APP_CTX, val);
        XposedBridge.log(TAG + " CAPTURE key=" + k + " len=" + val.length() + " sha=" + sha + " from=" + where);
    }

    private static int len(String s) {
        return s == null ? 0 : s.length();
    }

    private static boolean sessionReady() {
        synchronized (JishangHook.class) {
            // 四头都必须齐（authorization / x-bs-apt / miniwua / cookie）：
            // cookie 由 deeplink 直达极赏星球带出；x-bs-apt 缺时由持久化缓存补齐。
            return SEEN.get("authorization") != null && SEEN.get("x-bs-apt") != null
                    && SEEN.get("miniwua") != null && SEEN.get("cookie") != null;
        }
    }

    // ===================== 每日任务 =====================

    private static File stateFile(Context ctx, String day) {
        File dir = new File(ctx.getFilesDir(), "jishang");
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, day + ".txt");
    }

    private static List<String> readLines(File f) {
        List<String> out = new ArrayList<>();
        if (!f.exists()) return out;
        try {
            java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(new java.io.FileInputStream(f), StandardCharsets.UTF_8));
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (!line.isEmpty()) out.add(line);
            }
            br.close();
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** 按 code 去重写入：同码只保留最新一条（BLOCKED 会多轮重试，避免状态文件膨胀）。 */
    private static void appendLine(File f, String line) {
        try {
            String code = line.split("\t", -1)[0];
            List<String> kept = new ArrayList<>();
            for (String l : readLines(f)) {
                if (!l.split("\t", -1)[0].equals(code)) kept.add(l);
            }
            kept.add(line);
            StringBuilder sb = new StringBuilder();
            for (String l : kept) sb.append(l).append('\n');
            FileOutputStream fos = new FileOutputStream(f, false);
            fos.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            fos.close();
        } catch (Throwable t) {
            XposedBridge.log(TAG + " state write failed: " + t);
        }
    }

    private static void dailyJob(Context ctx) {
        try {
            String day = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
            File sf = stateFile(ctx, day);

            // 今天已处理完（SUCCESS / ALREADY_TODAY）的码
            Set<String> done = new HashSet<>();
            for (String line : readLines(sf)) {
                String[] p = line.split("\t", -1);
                if (p.length < 2) continue;
                String code = p[0], state = p[1];
                if (ST_SUCCESS.equals(state) || ST_ALREADY.equals(state)) {
                    done.add(code);
                }
            }
            List<String> pending = new ArrayList<>();
            for (String c : CODES) if (!done.contains(c)) pending.add(c);

            XposedBridge.log(TAG + " DAILY day=" + day + " total=" + CODES.length
                    + " done=" + done.size() + " pending=" + pending.size());
            if (pending.isEmpty()) {
                XposedBridge.log(TAG + " DAILY nothing to do (all handled today)");
                return;
            }

            // 等会话头捕获就绪（最多 25s）
            long wait = System.currentTimeMillis();
            while (!sessionReady() && System.currentTimeMillis() - wait < 25000) {
                try { Thread.sleep(500); } catch (InterruptedException ignored) {}
            }
            synchronized (JishangHook.class) {
                XposedBridge.log(TAG + " DAILY session: auth=" + (SEEN.get("authorization") != null)
                        + "(" + len(SEEN.get("authorization")) + ") xbs=" + (SEEN.get("x-bs-apt") != null)
                        + "(" + len(SEEN.get("x-bs-apt")) + ") miniwua=" + (SEEN.get("miniwua") != null)
                        + "(" + len(SEEN.get("miniwua")) + ") cookie=" + (SEEN.get("cookie") != null)
                        + "(" + len(SEEN.get("cookie")) + ")");
            }
            if (!sessionReady()) {
                XposedBridge.log(TAG + " DAILY abort: session headers not captured in 25s");
                return;
            }

            int ok = 0, already = 0, blocked = 0, invalid = 0, other = 0;
            for (int i = 0; i < pending.size(); i++) {
                String code = pending.get(i);
                String[] res = redeemOne(ctx, code); // [state, prizeName, desc]
                String state = res[0], prize = res[1], desc = res[2];
                appendLine(sf, code + "\t" + state + "\t" + sanitize(prize) + "\t" + sanitize(desc));
                if (ST_SUCCESS.equals(state)) ok++;
                else if (ST_ALREADY.equals(state)) already++;
                else if (ST_BLOCKED.equals(state)) blocked++;
                else if (ST_INVALID.equals(state)) invalid++;
                else other++;
                XposedBridge.log(TAG + " REDEEM [" + (i + 1) + "/" + pending.size() + "] " + code
                        + " -> " + state + " prize=" + prize + " desc=" + desc);
                try { Thread.sleep(1200); } catch (InterruptedException ignored) {}
            }

            String summary = "成功 " + ok + " / 已领 " + already + " / 未通过 " + blocked
                    + " / 无效 " + invalid + " / 其他 " + other;
            XposedBridge.log(TAG + " DAILY DONE " + summary);
            notifySummary(ctx, "极赏星球：兑换完成", summary);
        } catch (Throwable t) {
            XposedBridge.log(TAG + " DAILY failed: " + t);
        }
    }

    private static String sanitize(String s) {
        if (s == null) return "";
        return s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim();
    }

    // ===================== 单码兑换 =====================

    /** 返回 [state, prizeName, desc]。 */
    private static String[] redeemOne(Context ctx, String code) {
        try {
            String bizNo = UUID.randomUUID().toString();
            String params = "{"
                    + "\"bizNo\":\"" + bizNo + "\","
                    + "\"envInfo\":{"
                    + "\"appId\":\"\","
                    + "\"appVersion\":\"" + CLIENT_VERSION + "\","
                    + "\"extendInfo\":{\"clientName\":\"alipay\"},"
                    + "\"locale\":\"zh_CN\","
                    + "\"miniProgramVersion\":\"1.0.0\","
                    + "\"osType\":\"" + OS_NAME + "\","
                    + "\"osVersion\":\"" + OS_VERSION + "\","
                    + "\"sdkVersion\":\"\","
                    + "\"terminalType\":\"miniapp\","
                    + "\"tokenId\":\"\""
                    + "},"
                    + "\"redeemCode\":\"" + escapeJson(code) + "\""
                    + "}";
            String resp = postMgw(ctx, SVC_REDEEM, params);
            String[] cls = classify(resp);
            return cls;
        } catch (Throwable t) {
            XposedBridge.log(TAG + " redeemOne failed code=" + code + " err=" + t);
            return new String[]{ST_UNKNOWN, "", String.valueOf(t)};
        }
    }

    private static String escapeJson(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') sb.append('\\').append(c);
            else if (c == '\n') sb.append("\\n");
            else if (c == '\r') sb.append("\\r");
            else if (c == '\t') sb.append("\\t");
            else sb.append(c);
        }
        return sb.toString();
    }

    /** 把兑换响应归类为 SUCCESS / ALREADY_TODAY / BLOCKED / INVALID_CODE / BUSY / EMPTY / UNKNOWN。 */
    private static String[] classify(String resp) {
        try {
            org.json.JSONObject outer = new org.json.JSONObject(resp);
            String data = outer.optString("data", "");
            if (data.isEmpty()) return new String[]{ST_UNKNOWN, "", "no data"};
            org.json.JSONObject inner = new org.json.JSONObject(data);
            String rcode = inner.optString("resultCode", "");
            String desc = inner.optString("desc", "");
            String prize = inner.optString("prizeName", "");
            boolean ok = inner.optBoolean("success", false);
            if (ok && !prize.isEmpty()) return new String[]{ST_SUCCESS, prize, desc};
            if ("10001011".equals(rcode) || desc.contains("今日兑换次数已达上限"))
                return new String[]{ST_ALREADY, prize, desc};
            if (desc.contains("暂不符合领取条件")) return new String[]{ST_BLOCKED, prize, desc};
            if ("REWARDS_REDEEM_CODE_INVALID".equals(rcode) || desc.contains("请输入有效券码"))
                return new String[]{ST_INVALID, prize, desc};
            if (desc.contains("抢") && (desc.contains("完") || desc.contains("光")))
                return new String[]{ST_BUSY, prize, desc};
            if (desc.contains("核销") || desc.contains("未使用")) return new String[]{ST_EMPTY, prize, desc};
            return new String[]{ST_UNKNOWN, prize, desc};
        } catch (Throwable t) {
            return new String[]{ST_UNKNOWN, "", "parse error: " + t};
        }
    }

    // ===================== 协议：组包/签名/HTTP =====================

    private static String postMgw(Context ctx, String serviceCode, String paramsJson) throws Exception {
        String bodyJson = "[{\"params\":[" + paramsJson + "],\"serviceCode\":\"" + serviceCode + "\"}]";
        byte[] bodyBytes = bodyJson.getBytes(StandardCharsets.UTF_8);
        byte[] bodyGz = gzip(bodyBytes);
        long now = System.currentTimeMillis();
        String ts = c10to64(now);
        String requestData = Base64.encodeToString(bodyBytes, Base64.NO_WRAP);
        String content = "Operation-Type=" + OP_UNIFIED + "&Request-Data=" + requestData + "&Ts=" + ts;
        String sign = signWithSg(ctx, content);
        String rpcid = String.valueOf(now);

        URL u = new URL(MGW_URL);
        HttpURLConnection conn = (HttpURLConnection) u.openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(25000);
        conn.setFixedLengthStreamingMode(bodyGz.length);

        for (String[] kv : staticHeaders()) conn.setRequestProperty(kv[0], kv[1]);
        conn.setRequestProperty("operation-type", OP_UNIFIED);
        conn.setRequestProperty("ts", ts);
        conn.setRequestProperty("sign", sign);
        conn.setRequestProperty("rpcid", rpcid);
        conn.setRequestProperty("content-length", String.valueOf(bodyGz.length));
        synchronized (JishangHook.class) {
            for (String k : new String[]{"authorization", "x-bs-apt", "miniwua", "cookie"}) {
                String v = SEEN.get(k);
                if (v != null && v.length() > 0) conn.setRequestProperty(k, v);
            }
        }

        conn.connect();
        OutputStream os = conn.getOutputStream();
        os.write(bodyGz);
        os.close();

        int code = conn.getResponseCode();
        String resultStatus = conn.getHeaderField("result-status");
        InputStream is = (code >= 400) ? conn.getErrorStream() : conn.getInputStream();
        ByteArrayOutputStream ros = new ByteArrayOutputStream();
        if (is != null) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) ros.write(buf, 0, n);
            is.close();
        }
        byte[] rb = ros.toByteArray();
        if (rb.length >= 2 && (rb[0] & 0xff) == 0x1f && (rb[1] & 0xff) == 0x8b) {
            GZIPInputStream gin = new GZIPInputStream(new java.io.ByteArrayInputStream(rb));
            ByteArrayOutputStream tmp = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = gin.read(buf)) > 0) tmp.write(buf, 0, n);
            gin.close();
            rb = tmp.toByteArray();
        }
        XposedBridge.log(TAG + " HTTP " + serviceCode + " code=" + code + " result-status=" + resultStatus);
        return new String(rb, StandardCharsets.UTF_8);
    }

    private static String signWithSg(Context ctx, String content) throws Exception {
        ClassLoader cl = ctx.getClassLoader();
        Class<?> mgrCls = Class.forName("com.alibaba.wireless.security.open.SecurityGuardManager", true, cl);
        Object mgr = XposedHelpers.callStaticMethod(mgrCls, "getInstance", ctx);
        Object comp = XposedHelpers.callMethod(mgr, "getSecureSignatureComp");
        Class<?> cCls = Class.forName("com.alibaba.wireless.security.open.SecurityGuardParamContext", true, cl);
        Object pc = cCls.getDeclaredConstructor().newInstance();
        XposedHelpers.setObjectField(pc, "appKey", "rpc-sdk-online");
        XposedHelpers.setIntField(pc, "requestType", 4);
        HashMap<String, String> m = new HashMap<>();
        m.put("INPUT", content);
        XposedHelpers.setObjectField(pc, "paramMap", m);
        Object sign = XposedHelpers.callMethod(comp, "signRequest", pc, "");
        return String.valueOf(sign);
    }

    private static final String B64CHARS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz+/";

    private static String c10to64(long ms) {
        if (ms == 0) return "";
        StringBuilder sb = new StringBuilder();
        while (ms > 0) {
            sb.append(B64CHARS.charAt((int) (ms & 63)));
            ms >>>= 6;
        }
        return sb.reverse().toString();
    }

    private static byte[] gzip(byte[] data) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        GZIPOutputStream gz = new GZIPOutputStream(bos);
        gz.write(data);
        gz.close();
        return bos.toByteArray();
    }

    private static String[][] staticHeaders() {
        return new String[][]{
                {"accept-encoding", "gzip, deflate"},
                {"accept-language", "zh-Hans"},
                {"appid", "Android-container"},
                {"clientappmode", "student"},
                {"clientversion", CLIENT_VERSION},
                {"did", "aug6iUj1/esDANskq4AXR8HQ"},
                {"mmtp-ext-echo-c", "z"},
                {"nb_src_type", "tiny"},
                {"nb_url", "https://render.alipay.com/p/yuyan/180020010001278325/index.html"},
                {"nbappid", "2021005184680168"},
                {"nbversion", "0.2.2604031150.19"},
                {"package_nick", "1.0.87"},
                {"retryable2", "1"},
                {"rpc-attr-version", "0"},
                {"x-ant-i18n-support", "true"},
                {"visibleflag", "1"},
                {"x-mgw-client-env", "wifi,1_55,fg"},
                {"x-mgw-extension", "1"},
                {"x-nb-appid", "2021005184680168_android"},
                {"x-simple-rpc", "1"},
                {"version", "2"},
                {"content-type", "application/json"},
                {"content-encoding", "gzip"},
                {"signtype", "0"},
        };
    }

    // ===================== 通知 =====================

    private static void notifySummary(Context ctx, String title, String text) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) {
                XposedBridge.log(TAG + " notify: nm null");
                return;
            }
            String ch = "jishang";
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel c = new NotificationChannel(ch, "极赏星球兑换", NotificationManager.IMPORTANCE_DEFAULT);
                nm.createNotificationChannel(c);
            }
            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= 26) {
                b = new Notification.Builder(ctx, ch);
            } else {
                b = new Notification.Builder(ctx);
            }
            Notification n = b.setContentTitle(title)
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setSmallIcon(android.R.drawable.stat_notify_chat)
                    .setAutoCancel(true)
                    .build();
            LAST_NOTIFY = title + " | " + text;
            nm.notify(1001, n);
            XposedBridge.log(TAG + " notify posted: " + title + " | " + text);
        } catch (Throwable t) {
            XposedBridge.log(TAG + " notify failed: " + t);
            try {
                android.widget.Toast.makeText(ctx, title + "：" + text, android.widget.Toast.LENGTH_LONG).show();
            } catch (Throwable ignored) {
            }
        }
    }

    // ===================== GUI 只读访问器 =====================

    /** 固定兑换码表（GUI「兑换码」页用）。 */
    public static String[] codes() {
        return CODES.clone();
    }

    /** 读取某日状态文件的行（code\tstate\tprize\tdesc）；文件不存在返回空列表。 */
    public static List<String> stateLines(Context ctx, String day) {
        return readLines(stateFile(ctx, day));
    }

    /**
     * GUI 命令通道（跨进程有序广播，免 root / 免文件共享）：
     * <ul>
     *   <li>{@code cmd=query} → 结果数据为当日状态 JSON（{@link #statusJson(Context)}）</li>
     *   <li>{@code cmd=redeem} → 后台触发一次 {@link #dailyJob(Context)}，结果 {"ok":true} 或 {"ok":false,"busy":true}</li>
     * </ul>
     * 接收器在支付宝主进程里动态注册（RECEIVER_EXPORTED），只接受显式发往支付宝包名的广播。
     */
    private static void registerCmdReceiver(final Context ctx) {
        if (CMD_REGISTERED) return;
        synchronized (JishangHook.class) {
            if (CMD_REGISTERED) return;
            CMD_REGISTERED = true;
        }
        try {
            BroadcastReceiver r = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    try {
                        String cmd = intent == null ? null : intent.getStringExtra("cmd");
                        if ("redeem".equals(cmd)) {
                            if (JOB_RUNNING) {
                                reply(false, "{\"ok\":false,\"busy\":true}");
                                return;
                            }
                            JOB_RUNNING = true;
                            Thread t = new Thread(new Runnable() {
                                @Override
                                public void run() {
                                    try {
                                        dailyJob(ctx);
                                    } finally {
                                        JOB_RUNNING = false;
                                    }
                                }
                            }, "JishangDailyManual");
                            t.setDaemon(true);
                            t.start();
                            reply(true, "{\"ok\":true}");
                            return;
                        }
                        reply(true, statusJson(ctx));
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + " cmd failed: " + t);
                    }
                }

                private void reply(boolean ok, String data) {
                    try {
                        setResultCode(ok ? Activity.RESULT_OK : Activity.RESULT_CANCELED);
                        setResultData(data);
                    } catch (Throwable ignored) {
                        // 非有序广播时不能回传结果：忽略
                    }
                }
            };
            IntentFilter f = new IntentFilter(CMD_ACTION);
            if (Build.VERSION.SDK_INT >= 33) {
                ctx.registerReceiver(r, f, Context.RECEIVER_EXPORTED);
            } else {
                ctx.registerReceiver(r, f);
            }
            XposedBridge.log(TAG + ": cmd receiver registered");
        } catch (Throwable t) {
            CMD_REGISTERED = false;
            XposedBridge.log(TAG + ": cmd receiver fail: " + t);
        }
    }

    /** 当日状态 JSON（给 GUI 广播回传用；不含任何会话头原文）。 */
    private static String statusJson(Context ctx) {
        try {
            String day = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
            Map<String, String[]> m = new HashMap<>();
            for (String line : stateLines(ctx, day)) {
                String[] p = line.split("\t", -1);
                if (p.length >= 2) m.put(p[0], p);
            }
            int success = 0, already = 0, blocked = 0, invalid = 0, busy = 0, empty = 0, unknown = 0, pending = 0;
            JSONArray arr = new JSONArray();
            for (String code : CODES) {
                String[] p = m.get(code);
                String st = p != null ? p[1] : "PENDING";
                if (ST_SUCCESS.equals(st)) success++;
                else if (ST_ALREADY.equals(st)) already++;
                else if (ST_BLOCKED.equals(st)) blocked++;
                else if (ST_INVALID.equals(st)) invalid++;
                else if (ST_BUSY.equals(st)) busy++;
                else if (ST_EMPTY.equals(st)) empty++;
                else if (ST_UNKNOWN.equals(st)) unknown++;
                else { st = "PENDING"; pending++; }
                JSONObject e = new JSONObject();
                e.put("code", code);
                e.put("state", st);
                e.put("prize", p != null && p.length > 2 ? p[2] : "");
                e.put("desc", p != null && p.length > 3 ? p[3] : "");
                arr.put(e);
            }
            JSONObject o = new JSONObject();
            o.put("day", day);
            o.put("total", CODES.length);
            o.put("success", success);
            o.put("already", already);
            o.put("blocked", blocked);
            o.put("invalid", invalid);
            o.put("busy", busy);
            o.put("empty", empty);
            o.put("unknown", unknown);
            o.put("pending", pending);
            o.put("running", JOB_RUNNING);
            o.put("ready", sessionReady());
            o.put("lastNotify", LAST_NOTIFY);
            o.put("codes", arr);
            return o.toString();
        } catch (Throwable t) {
            return "{\"error\":\"" + escapeJson(String.valueOf(t)) + "\"}";
        }
    }

    private static String sha8(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 4; i++) sb.append(String.format("%02x", d[i]));
            return sb.toString();
        } catch (Exception e) {
            return "?";
        }
    }
}
