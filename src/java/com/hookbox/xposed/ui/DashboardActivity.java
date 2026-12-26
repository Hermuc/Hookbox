package com.hookbox.xposed.ui;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Hookbox 仪表盘（仿浅色极简卡片风）。
 *
 * <p>纯代码构建界面（无 res/XML）；数据来自支付宝进程里的模块广播通道：
 * {@code com.hookbox.xposed.CMD} + {@code cmd=query|redeem} 经有序广播回传结果。
 * 模块未运行（支付宝未启动/未注入）时界面显示「未运行」。
 */
public class DashboardActivity extends Activity {

    // ---- 配色（对照参考截图：浅灰底 + 纯白卡片 + 主蓝 + 灰色骨架块）----
    private static final int C_PAGE = 0xFFF4F5F8;
    private static final int C_CARD = 0xFFFFFFFF;
    private static final int C_INK = 0xFF1C1C1E;
    private static final int C_SUB = 0xFF8E8E93;
    private static final int C_TRACK = 0xFFF1F2F5;
    private static final int C_BLUE = 0xFF1E88F7;
    private static final int C_BLUE_SOFT = 0xFFE8F1FD;
    private static final int C_BORDER = 0xFFE9EAEE;
    private static final int C_GREEN = 0xFF1F9D4C;
    private static final int C_GREEN_SOFT = 0xFFE7F7EC;
    private static final int C_RED = 0xFFD93025;
    private static final int C_RED_SOFT = 0xFFFDECEA;
    private static final int C_ORANGE = 0xFFB26A00;
    private static final int C_ORANGE_SOFT = 0xFFFFF4E2;

    private static final String CMD_ACTION = "com.hookbox.xposed.CMD";
    private static final String ALIPAY = "com.eg.android.AlipayGphone";

    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private static final String[] TAB_LABELS = {"仪表盘", "兑换码", "日志", "工具"};
    private static final int[] TAB_ICONS = {
            IconView.GRID, IconView.DOC, IconView.LINES, IconView.SLIDER,
    };

    private final Handler ui = new Handler(Looper.getMainLooper());

    private JSONObject status;
    private boolean connected;

    private TextView headerTitle;
    private FrameLayout host;
    private final LinearLayout[] navItems = new LinearLayout[4];
    private final IconView[] navIcons = new IconView[4];
    private final TextView[] navTexts = new TextView[4];
    private int tab;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= 21) {
            getWindow().setStatusBarColor(C_PAGE);
            getWindow().setNavigationBarColor(C_PAGE);
        }
        if (Build.VERSION.SDK_INT >= 26) {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
        buildChrome();
        switchTab(0);
    }

    @Override
    protected void onResume() {
        super.onResume();
        query();
    }

    // ===================== 骨架（标题栏 / 页面容器 / 底部导航） =====================

    private void buildChrome() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(C_PAGE);
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                if (Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars());
                    v.setPadding(0, i.top, 0, i.bottom);
                    return WindowInsets.CONSUMED;
                }
                v.setPadding(0, insets.getSystemWindowInsetTop(), 0, insets.getSystemWindowInsetBottom());
                return insets;
            }
        });

        // 标题栏：大标题 + 右侧圆形铅笔按钮（刷新）
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(22), dp(14), dp(22), dp(8));
        headerTitle = text("仪表盘", 28, C_INK, true);
        header.addView(headerTitle, new LinearLayout.LayoutParams(0, WRAP, 1));

        FrameLayout edit = new FrameLayout(this);
        edit.setBackground(round(C_CARD, 22, C_BORDER));
        edit.addView(new IconView(this, IconView.PENCIL, C_INK), centered(dp(22), dp(22)));
        edit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                query();
            }
        });
        header.addView(edit, new LinearLayout.LayoutParams(dp(44), dp(44)));
        root.addView(header);

        // 页面容器
        host = new FrameLayout(this);
        root.addView(host, new LinearLayout.LayoutParams(MATCH, 0, 1));

        // 底部胶囊导航
        LinearLayout navWrap = new LinearLayout(this);
        navWrap.setPadding(dp(14), dp(4), dp(14), dp(12));
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackground(round(C_CARD, 30, C_BORDER));
        bar.setPadding(dp(8), dp(8), dp(8), dp(8));
        navWrap.addView(bar, new LinearLayout.LayoutParams(MATCH, WRAP));
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            IconView ic = new IconView(this, TAB_ICONS[i], C_SUB);
            item.addView(ic, new LinearLayout.LayoutParams(dp(22), dp(22)));
            TextView tv = text(TAB_LABELS[i], 11, C_SUB, false);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(WRAP, WRAP);
            tlp.topMargin = dp(3);
            item.addView(tv, tlp);
            item.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    switchTab(idx);
                }
            });
            navItems[i] = item;
            navIcons[i] = ic;
            navTexts[i] = tv;
            bar.addView(item, new LinearLayout.LayoutParams(0, dp(58), 1));
        }
        root.addView(navWrap);

        setContentView(root);
    }

    private void switchTab(int t) {
        tab = t;
        headerTitle.setText(TAB_LABELS[t]);
        for (int i = 0; i < 4; i++) {
            boolean sel = i == t;
            int fg = sel ? C_BLUE : 0xFF3A3A3C;
            navIcons[i].setIconColor(fg);
            navTexts[i].setTextColor(fg);
            navItems[i].setBackground(sel ? round(C_BLUE_SOFT, 26, 0) : null);
        }
        render();
    }

    private void render() {
        if (host == null) return;
        host.removeAllViews();
        View page;
        switch (tab) {
            case 1:
                page = pageCodes();
                break;
            case 2:
                page = pageLog();
                break;
            case 3:
                page = pageTools();
                break;
            default:
                page = pageDash();
                break;
        }
        host.addView(page, new FrameLayout.LayoutParams(MATCH, MATCH));
    }

    // ===================== 页面：仪表盘 =====================

    private View pageDash() {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(4), dp(18), dp(20));
        sv.addView(box);
        box.addView(statusCard());
        box.addView(statsCard());
        box.addView(configCard());
        box.addView(timerCard());
        return sv;
    }

    private View statusCard() {
        LinearLayout card = card();
        LinearLayout r1 = new LinearLayout(this);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        r1.setGravity(Gravity.CENTER_VERTICAL);
        r1.addView(new IconView(this, IconView.PULSE, C_INK), new LinearLayout.LayoutParams(dp(18), dp(18)));
        TextView t1 = text("状态", 16, C_INK, true);
        LinearLayout.LayoutParams t1lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        t1lp.leftMargin = dp(8);
        r1.addView(t1, t1lp);
        TextView tag = text(statusTag(), 12, statusTagColor(), false);
        tag.setPadding(dp(9), dp(4), dp(9), dp(4));
        tag.setBackground(round(C_TRACK, 12, 0));
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(WRAP, WRAP);
        tagLp.leftMargin = dp(10);
        r1.addView(tag, tagLp);
        card.addView(r1);

        // 中排：灰圆 icon + 今日成功大数 + 蓝色圆形按钮（立即兑换）
        LinearLayout r2 = new LinearLayout(this);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        r2.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams r2lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        r2lp.topMargin = dp(16);
        card.addView(r2, r2lp);

        FrameLayout left = new FrameLayout(this);
        left.setBackground(round(C_TRACK, 30, 0));
        left.addView(new IconView(this, IconView.GLOBE, 0xFF6B6B70), centered(dp(26), dp(26)));
        r2.addView(left, new LinearLayout.LayoutParams(dp(60), dp(60)));

        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, WRAP, 1);
        mlp.leftMargin = dp(14);
        r2.addView(mid, mlp);
        mid.addView(text("今日成功", 12, C_SUB, false));
        mid.addView(text(isConnected() ? (success() + " / " + total()) : ("— / " + total()), 26, C_INK, true));
        mid.addView(text(isConnected() ? ("已处理 " + done() + " 码") : "等待连接支付宝进程", 12, C_SUB, false));

        FrameLayout play = new FrameLayout(this);
        play.setBackground(round(C_BLUE, 44, 0));
        play.addView(new IconView(this, IconView.PLAY, 0xFFFFFFFF), centered(dp(32), dp(32)));
        play.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendRedeem();
            }
        });
        r2.addView(play, new LinearLayout.LayoutParams(dp(88), dp(88)));

        // 两列：作用域 / 会话
        LinearLayout r3 = new LinearLayout(this);
        r3.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r3lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        r3lp.topMargin = dp(18);
        card.addView(r3, r3lp);
        r3.addView(col("作用域", "2 个应用"), new LinearLayout.LayoutParams(0, WRAP, 1));
        r3.addView(col("会话", isConnected() ? (ready() ? "就绪" : "等待抓头") : "—"),
                new LinearLayout.LayoutParams(0, WRAP, 1));
        return card;
    }

    private View statsCard() {
        LinearLayout card = card();
        card.addView(titleRow(IconView.DOC, "兑换统计"));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(MATCH, WRAP);
        rlp.topMargin = dp(14);
        card.addView(row, rlp);

        row.addView(statBlock(IconView.UP, "成功",
                isConnected() ? String.valueOf(success()) : "0",
                "当日累计 " + total() + " 码"), new LinearLayout.LayoutParams(0, WRAP, 1));
        LinearLayout.LayoutParams rrp = new LinearLayout.LayoutParams(0, WRAP, 1);
        rrp.leftMargin = dp(10);
        row.addView(statBlock(IconView.DOWN, "未通过",
                isConnected() ? String.valueOf(bad() + invalid()) : "0",
                "无效 " + (isConnected() ? invalid() : 0) + " · 未通过 " + (isConnected() ? bad() : 0)), rrp);
        return card;
    }

    private LinearLayout statBlock(int arrow, String label, String value, String sub) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setBackground(round(C_TRACK, 20, 0));
        b.setPadding(dp(14), dp(14), dp(14), dp(14));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(new IconView(this, arrow, C_BLUE), new LinearLayout.LayoutParams(dp(14), dp(14)));
        TextView lt = text(label, 13, 0xFF3C3C43, false);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(WRAP, WRAP);
        tlp.leftMargin = dp(4);
        top.addView(lt, tlp);
        b.addView(top);

        LinearLayout valRow = new LinearLayout(this);
        valRow.setOrientation(LinearLayout.HORIZONTAL);
        valRow.setGravity(Gravity.BOTTOM);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(WRAP, WRAP);
        vlp.topMargin = dp(8);
        b.addView(valRow, vlp);
        valRow.addView(text(value, 30, C_INK, true));
        TextView unit = text(" 码", 12, C_SUB, false);
        valRow.addView(unit);

        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(WRAP, WRAP);
        slp.topMargin = dp(4);
        b.addView(text(sub, 11, C_SUB, false), slp);
        return b;
    }

    private View configCard() {
        LinearLayout card = card();
        LinearLayout r1 = new LinearLayout(this);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        r1.setGravity(Gravity.CENTER_VERTICAL);
        r1.addView(new IconView(this, IconView.DOC, C_INK), new LinearLayout.LayoutParams(dp(18), dp(18)));
        TextView t1 = text("配置", 16, C_INK, true);
        LinearLayout.LayoutParams t1lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        t1lp.leftMargin = dp(8);
        r1.addView(t1, t1lp);
        r1.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        IconView refresh = new IconView(this, IconView.REFRESH, C_SUB);
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                query();
            }
        });
        r1.addView(refresh, new LinearLayout.LayoutParams(dp(20), dp(20)));
        IconView chev = new IconView(this, IconView.CHEVRON, C_SUB);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(18), dp(18));
        clp.leftMargin = dp(10);
        r1.addView(chev, clp);
        card.addView(r1);

        LinearLayout r2 = new LinearLayout(this);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams r2lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        r2lp.topMargin = dp(14);
        card.addView(r2, r2lp);
        r2.addView(text("兑换码表", 13, C_SUB, false), new LinearLayout.LayoutParams(0, WRAP, 1));
        r2.addView(text("本地 · " + total() + " 码", 13, C_SUB, false));

        LinearLayout r3 = new LinearLayout(this);
        r3.setOrientation(LinearLayout.HORIZONTAL);
        r3.setGravity(Gravity.BOTTOM);
        LinearLayout.LayoutParams r3lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        r3lp.topMargin = dp(4);
        card.addView(r3, r3lp);
        int pct = isConnected() && total() > 0 ? Math.round(100f * success() / total()) : 0;
        r3.addView(text((isConnected() ? success() : 0) + "/" + total() + " 码", 24, C_INK, true),
                new LinearLayout.LayoutParams(0, WRAP, 1));
        r3.addView(text("成功率 " + pct + "%", 14, C_SUB, false));

        WaveView wave = new WaveView(this, isConnected() && total() > 0 ? (float) success() / total() : 0f);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(MATCH, dp(22));
        wlp.topMargin = dp(10);
        card.addView(wave, wlp);

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchTab(1);
            }
        });
        return card;
    }

    private View timerCard() {
        LinearLayout card = card();
        card.addView(titleRow(IconView.CLOCK, "定时"));
        TextView big = text("每日 00:00", 24, C_INK, true);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(WRAP, WRAP);
        blp.topMargin = dp(12);
        card.addView(big, blp);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(WRAP, WRAP);
        slp.topMargin = dp(4);
        card.addView(text("KernelSU service.d · 首页 → 极赏星球 deeplink", 12, C_SUB, false), slp);
        return card;
    }

    // ===================== 页面：兑换码 =====================

    private View pageCodes() {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(4), dp(18), dp(20));
        sv.addView(box);
        LinearLayout card = card();
        if (!isConnected()) {
            card.addView(text("未连接支付宝进程：支付宝未启动或模块未生效。", 14, C_SUB, false));
        } else {
            JSONArray arr = status.optJSONArray("codes");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject e = arr.optJSONObject(i);
                    if (e == null) continue;
                    String code = e.optString("code", "");
                    String st = e.optString("state", "PENDING");
                    String desc = e.optString("desc", "");
                    LinearLayout row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.VERTICAL);
                    row.setPadding(0, dp(8), 0, dp(8));
                    LinearLayout line1 = new LinearLayout(this);
                    line1.setOrientation(LinearLayout.HORIZONTAL);
                    line1.setGravity(Gravity.CENTER_VERTICAL);
                    line1.addView(text(code, 15, C_INK, false), new LinearLayout.LayoutParams(0, WRAP, 1));
                    TextView chip = text(stateLabel(st), 11, stateColor(st), false);
                    chip.setPadding(dp(8), dp(3), dp(8), dp(3));
                    chip.setBackground(round(stateBg(st), 10, 0));
                    line1.addView(chip);
                    row.addView(line1);
                    if (!desc.isEmpty()) {
                        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(WRAP, WRAP);
                        dlp.topMargin = dp(2);
                        row.addView(text(desc, 11, C_SUB, false), dlp);
                    }
                    card.addView(row);
                }
            }
        }
        box.addView(card);
        return sv;
    }

    // ===================== 页面：日志 =====================

    private View pageLog() {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(4), dp(18), dp(20));
        sv.addView(box);

        LinearLayout card = card();
        card.addView(titleRow(IconView.LINES, "最近通知"));
        String last = isConnected() ? status.optString("lastNotify", "") : "";
        TextView body = text(last.isEmpty() ? "—" : last, 14, C_INK, false);
        body.setLineSpacing(dp(4), 1f);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(MATCH, WRAP);
        blp.topMargin = dp(12);
        card.addView(body, blp);
        box.addView(card);

        LinearLayout card2 = card();
        card2.addView(titleRow(IconView.DOC, "说明"));
        String[][] rows = {
                {"状态文件", "files/jishang/<day>.txt"},
                {"同步通道", "有序广播 " + CMD_ACTION},
                {"命令", "query 读状态 · redeem 立即兑换"},
                {"数据来源", "支付宝进程内的模块 hook"},
        };
        for (String[] r : rows) {
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(MATCH, WRAP);
            llp.topMargin = dp(10);
            card2.addView(line, llp);
            line.addView(text(r[0], 13, C_SUB, false), new LinearLayout.LayoutParams(0, WRAP, 1));
            line.addView(text(r[1], 13, C_INK, false));
        }
        box.addView(card2);
        return sv;
    }

    // ===================== 页面：工具 =====================

    private View pageTools() {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(4), dp(18), dp(20));
        sv.addView(box);

        LinearLayout card = card();
        card.addView(titleRow(IconView.SLIDER, "操作"));
        TextView b1 = primaryButton("立即兑换（今日未处理码）");
        LinearLayout.LayoutParams b1lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        b1lp.topMargin = dp(16);
        card.addView(b1, b1lp);
        TextView b2 = outlineButton("刷新状态", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                query();
            }
        });
        LinearLayout.LayoutParams b2lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        b2lp.topMargin = dp(10);
        card.addView(b2, b2lp);
        TextView b3 = outlineButton("打开支付宝", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openAlipay();
            }
        });
        LinearLayout.LayoutParams b3lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        b3lp.topMargin = dp(10);
        card.addView(b3, b3lp);
        box.addView(card);

        LinearLayout card2 = card();
        card2.addView(titleRow(IconView.GLOBE, "模块"));
        String[][] rows = {
                {"包名", "com.hookbox.xposed"},
                {"作用域", "AlipayGphone · cloudora.android"},
                {"兑换码", isConnected() ? total() + " 个（内嵌 CODES）" : "—"},
                {"定时", "service.d / jishang-daily.sh"},
        };
        for (String[] r : rows) {
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(MATCH, WRAP);
            llp.topMargin = dp(10);
            card2.addView(line, llp);
            line.addView(text(r[0], 13, C_SUB, false), new LinearLayout.LayoutParams(0, WRAP, 1));
            line.addView(text(r[1], 13, C_INK, false));
        }
        box.addView(card2);
        return sv;
    }

    private TextView primaryButton(String label) {
        TextView b = text(label, 16, 0xFFFFFFFF, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(round(C_BLUE, 26, 0));
        b.setPadding(dp(12), dp(15), dp(12), dp(15));
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendRedeem();
            }
        });
        return b;
    }

    private TextView outlineButton(String label, View.OnClickListener l) {
        TextView b = text(label, 16, C_BLUE, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(round(C_CARD, 26, C_BORDER));
        b.setPadding(dp(12), dp(15), dp(12), dp(15));
        b.setOnClickListener(l);
        return b;
    }

    // ===================== 广播通道（query / redeem） =====================

    private void query() {
        Intent i = new Intent(CMD_ACTION);
        i.setPackage(ALIPAY);
        i.putExtra("cmd", "query");
        BroadcastReceiver fin = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                int code = getResultCode();
                String data = getResultData();
                boolean ok = code == Activity.RESULT_OK && data != null;
                JSONObject parsed = null;
                if (ok) {
                    try {
                        parsed = new JSONObject(data);
                    } catch (Throwable ignored) {
                        ok = false;
                    }
                }
                connected = ok;
                status = parsed;
                render();
            }
        };
        try {
            sendOrderedBroadcast(i, null, fin, ui, Activity.RESULT_CANCELED, null, null);
        } catch (Throwable t) {
            connected = false;
            status = null;
            render();
        }
    }

    private void sendRedeem() {
        Intent i = new Intent(CMD_ACTION);
        i.setPackage(ALIPAY);
        i.putExtra("cmd", "redeem");
        BroadcastReceiver fin = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                int code = getResultCode();
                String data = getResultData();
                if (code == Activity.RESULT_OK && data != null && data.contains("\"ok\":true")) {
                    Toast.makeText(DashboardActivity.this, "已开始兑换今日未处理码", Toast.LENGTH_SHORT).show();
                    ui.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            query();
                        }
                    }, 1500);
                } else if (data != null && data.contains("busy")) {
                    Toast.makeText(DashboardActivity.this, "上一次兑换仍在运行", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(DashboardActivity.this, "模块未连接（需支付宝进程运行）", Toast.LENGTH_SHORT).show();
                }
            }
        };
        try {
            sendOrderedBroadcast(i, null, fin, ui, Activity.RESULT_CANCELED, null, null);
        } catch (Throwable t) {
            Toast.makeText(this, "发送失败", Toast.LENGTH_SHORT).show();
        }
    }

    private void openAlipay() {
        try {
            Intent li = getPackageManager().getLaunchIntentForPackage(ALIPAY);
            if (li != null) {
                li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(li);
            } else {
                Toast.makeText(this, "未安装支付宝", Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable t) {
            Toast.makeText(this, "打开失败", Toast.LENGTH_SHORT).show();
        }
    }

    // ===================== 数据访问 =====================

    private boolean isConnected() {
        return connected && status != null;
    }

    private boolean ready() {
        return isConnected() && status.optBoolean("ready", false);
    }

    private boolean running() {
        return isConnected() && status.optBoolean("running", false);
    }

    private int num(String key) {
        return status != null ? status.optInt(key, 0) : 0;
    }

    private int total() {
        return status != null ? status.optInt("total", 17) : 17;
    }

    private int success() {
        return num("success");
    }

    private int already() {
        return num("already");
    }

    private int invalid() {
        return num("invalid");
    }

    private int pending() {
        return num("pending");
    }

    private int bad() {
        return num("blocked") + num("busy") + num("empty") + num("unknown");
    }

    private int done() {
        return success() + already();
    }

    private String statusTag() {
        if (!isConnected()) return "未运行";
        if (running()) return "运行中";
        if (pending() == 0 && (success() + already() + invalid() + bad()) > 0) return "今日已完成";
        return "待命";
    }

    private int statusTagColor() {
        if (!isConnected()) return C_SUB;
        if (running()) return C_BLUE;
        if (pending() == 0 && (success() + already() + invalid() + bad()) > 0) return C_GREEN;
        return C_INK;
    }

    private String stateLabel(String st) {
        if ("SUCCESS".equals(st)) return "成功";
        if ("ALREADY_TODAY".equals(st)) return "今日已领";
        if ("BLOCKED".equals(st)) return "未通过";
        if ("INVALID_CODE".equals(st)) return "无效码";
        if ("BUSY".equals(st)) return "已抢完";
        if ("EMPTY".equals(st)) return "待核销";
        if ("UNKNOWN".equals(st)) return "未知";
        return "待处理";
    }

    private int stateColor(String st) {
        if ("SUCCESS".equals(st)) return C_GREEN;
        if ("ALREADY_TODAY".equals(st)) return C_BLUE;
        if ("INVALID_CODE".equals(st)) return C_RED;
        if ("BLOCKED".equals(st) || "BUSY".equals(st) || "EMPTY".equals(st)) return C_ORANGE;
        return C_SUB;
    }

    private int stateBg(String st) {
        if ("SUCCESS".equals(st)) return C_GREEN_SOFT;
        if ("ALREADY_TODAY".equals(st)) return C_BLUE_SOFT;
        if ("INVALID_CODE".equals(st)) return C_RED_SOFT;
        if ("BLOCKED".equals(st) || "BUSY".equals(st) || "EMPTY".equals(st)) return C_ORANGE_SOFT;
        return C_TRACK;
    }

    // ===================== 通用小工具 =====================

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private TextView text(String s, float sizeSp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        tv.setTextColor(color);
        tv.setIncludeFontPadding(false);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private GradientDrawable round(int fill, float radiusDp, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        if (strokeColor != 0) g.setStroke(Math.max(1, dp(1)), strokeColor);
        return g;
    }

    private FrameLayout.LayoutParams centered(int w, int h) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h);
        lp.gravity = Gravity.CENTER;
        return lp;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(C_CARD, 28, C_BORDER));
        c.setPadding(dp(20), dp(20), dp(20), dp(20));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.bottomMargin = dp(14);
        c.setLayoutParams(lp);
        return c;
    }

    private LinearLayout titleRow(int icon, String title) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(new IconView(this, icon, C_INK), new LinearLayout.LayoutParams(dp(18), dp(18)));
        TextView t = text(title, 16, C_INK, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(WRAP, WRAP);
        tlp.leftMargin = dp(8);
        row.addView(t, tlp);
        return row;
    }

    private LinearLayout col(String k, String v) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.addView(text(k, 12, C_SUB, false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        lp.topMargin = dp(4);
        l.addView(text(v, 16, C_INK, true), lp);
        return l;
    }

    // ===================== 自绘图形 =====================

    /** 线框图标（按比例绘制，颜色可切换）。 */
    static final class IconView extends View {
        static final int GRID = 1;
        static final int GLOBE = 2;
        static final int DOC = 3;
        static final int SLIDER = 4;
        static final int PULSE = 5;
        static final int PLAY = 6;
        static final int PENCIL = 7;
        static final int REFRESH = 8;
        static final int CHEVRON = 9;
        static final int UP = 10;
        static final int DOWN = 11;
        static final int CLOCK = 12;
        static final int LINES = 13;

        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int kind;
        private int color;

        IconView(Context c, int kind, int color) {
            super(c);
            this.kind = kind;
            this.color = color;
        }

        void setIconColor(int color) {
            this.color = color;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth();
            float h = getHeight();
            float s = Math.min(w, h);
            if (s <= 0) return;
            p.setColor(color);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(s * 0.11f);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            switch (kind) {
                case PULSE: {
                    Path path = new Path();
                    path.moveTo(s * 0.04f, h * 0.55f);
                    path.lineTo(s * 0.28f, h * 0.55f);
                    path.lineTo(s * 0.40f, h * 0.22f);
                    path.lineTo(s * 0.56f, h * 0.78f);
                    path.lineTo(s * 0.68f, h * 0.50f);
                    path.lineTo(s * 0.96f, h * 0.50f);
                    c.drawPath(path, p);
                    break;
                }
                case PLAY: {
                    p.setStyle(Paint.Style.FILL);
                    Path path = new Path();
                    path.moveTo(w * 0.38f, h * 0.28f);
                    path.lineTo(w * 0.76f, h * 0.50f);
                    path.lineTo(w * 0.38f, h * 0.72f);
                    path.close();
                    c.drawPath(path, p);
                    break;
                }
                case GLOBE: {
                    c.drawCircle(w / 2f, h / 2f, s * 0.38f, p);
                    RectF oval = new RectF(w / 2f - s * 0.17f, h / 2f - s * 0.38f,
                            w / 2f + s * 0.17f, h / 2f + s * 0.38f);
                    c.drawOval(oval, p);
                    c.drawLine(w * 0.12f, h / 2f, w * 0.88f, h / 2f, p);
                    break;
                }
                case GRID: {
                    p.setStyle(Paint.Style.FILL);
                    float sz = s * 0.30f;
                    float gap = s * 0.10f;
                    float x0 = w / 2f - gap / 2 - sz;
                    float y0 = h / 2f - gap / 2 - sz;
                    RectF r;
                    r = new RectF(x0, y0, x0 + sz, y0 + sz);
                    c.drawRoundRect(r, s * 0.08f, s * 0.08f, p);
                    r = new RectF(w / 2f + gap / 2, y0, w / 2f + gap / 2 + sz, y0 + sz);
                    c.drawRoundRect(r, s * 0.08f, s * 0.08f, p);
                    r = new RectF(x0, h / 2f + gap / 2, x0 + sz, h / 2f + gap / 2 + sz);
                    c.drawRoundRect(r, s * 0.08f, s * 0.08f, p);
                    r = new RectF(w / 2f + gap / 2, h / 2f + gap / 2, w / 2f + gap / 2 + sz, h / 2f + gap / 2 + sz);
                    c.drawRoundRect(r, s * 0.08f, s * 0.08f, p);
                    break;
                }
                case DOC: {
                    RectF r = new RectF(w * 0.24f, h * 0.14f, w * 0.76f, h * 0.86f);
                    c.drawRoundRect(r, s * 0.10f, s * 0.10f, p);
                    c.drawLine(w * 0.36f, h * 0.42f, w * 0.64f, h * 0.42f, p);
                    c.drawLine(w * 0.36f, h * 0.60f, w * 0.58f, h * 0.60f, p);
                    break;
                }
                case SLIDER: {
                    for (int i = 0; i < 3; i++) {
                        float y = h * (0.28f + 0.22f * i);
                        c.drawLine(w * 0.16f, y, w * 0.84f, y, p);
                        float kx = w * (i == 0 ? 0.62f : i == 1 ? 0.36f : 0.70f);
                        p.setStyle(Paint.Style.FILL);
                        c.drawCircle(kx, y, s * 0.09f, p);
                        p.setStyle(Paint.Style.STROKE);
                    }
                    break;
                }
                case LINES: {
                    c.drawLine(w * 0.16f, h * 0.28f, w * 0.84f, h * 0.28f, p);
                    c.drawLine(w * 0.16f, h * 0.50f, w * 0.68f, h * 0.50f, p);
                    c.drawLine(w * 0.16f, h * 0.72f, w * 0.76f, h * 0.72f, p);
                    break;
                }
                case PENCIL: {
                    Path path = new Path();
                    path.moveTo(w * 0.24f, h * 0.76f);
                    path.lineTo(w * 0.30f, h * 0.56f);
                    path.lineTo(w * 0.68f, h * 0.18f);
                    path.lineTo(w * 0.82f, h * 0.32f);
                    path.lineTo(w * 0.44f, h * 0.70f);
                    path.close();
                    c.drawPath(path, p);
                    break;
                }
                case REFRESH: {
                    RectF oval = new RectF(w * 0.18f, h * 0.18f, w * 0.82f, h * 0.82f);
                    c.drawArc(oval, -60, 300, false, p);
                    c.drawLine(w * 0.56f, h * 0.12f, w * 0.74f, h * 0.22f, p);
                    c.drawLine(w * 0.56f, h * 0.12f, w * 0.68f, h * 0.30f, p);
                    break;
                }
                case CHEVRON: {
                    c.drawLine(w * 0.38f, h * 0.24f, w * 0.66f, h * 0.50f, p);
                    c.drawLine(w * 0.66f, h * 0.50f, w * 0.38f, h * 0.76f, p);
                    break;
                }
                case UP: {
                    c.drawLine(w * 0.50f, h * 0.80f, w * 0.50f, h * 0.24f, p);
                    c.drawLine(w * 0.28f, h * 0.44f, w * 0.50f, h * 0.22f, p);
                    c.drawLine(w * 0.72f, h * 0.44f, w * 0.50f, h * 0.22f, p);
                    break;
                }
                case DOWN: {
                    c.drawLine(w * 0.50f, h * 0.20f, w * 0.50f, h * 0.76f, p);
                    c.drawLine(w * 0.28f, h * 0.56f, w * 0.50f, h * 0.78f, p);
                    c.drawLine(w * 0.72f, h * 0.56f, w * 0.50f, h * 0.78f, p);
                    break;
                }
                case CLOCK: {
                    c.drawCircle(w / 2f, h / 2f, s * 0.38f, p);
                    c.drawLine(w / 2f, h / 2f, w / 2f, h * 0.30f, p);
                    c.drawLine(w / 2f, h / 2f, w * 0.66f, h * 0.56f, p);
                    break;
                }
                default:
                    break;
            }
        }
    }

    /** 波形进度条（蓝色波浪到完成比例，末端圆点，余段灰色）。 */
    static final class WaveView extends View {
        private final Paint blue = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint grey = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float progress;

        WaveView(Context c, float progress) {
            super(c);
            this.progress = Math.max(0f, Math.min(1f, progress));
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;
            float cy = h / 2f;
            float amp = h * 0.28f;
            grey.setColor(0xFFE8E9ED);
            grey.setStrokeWidth(h * 0.16f);
            grey.setStrokeCap(Paint.Cap.ROUND);
            c.drawLine(h * 0.3f, cy, w - h * 0.3f, cy, grey);

            float px = progress * w;
            blue.setColor(C_BLUE);
            blue.setStyle(Paint.Style.STROKE);
            blue.setStrokeWidth(h * 0.22f);
            blue.setStrokeCap(Paint.Cap.ROUND);
            if (px > 0) {
                Path path = new Path();
                path.moveTo(0, cy);
                for (float x = 1; x <= px; x += 2) {
                    double y = cy + Math.sin(x / (h * 0.55)) * amp;
                    path.lineTo(x, (float) y);
                }
                c.drawPath(path, blue);
            }
            blue.setStyle(Paint.Style.FILL);
            float dotX = Math.max(h * 0.3f, Math.min(w - h * 0.3f, px));
            c.drawCircle(dotX, cy, h * 0.16f, blue);
        }
    }
}
