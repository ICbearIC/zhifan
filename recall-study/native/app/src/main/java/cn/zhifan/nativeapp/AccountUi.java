package cn.zhifan.nativeapp;

import android.animation.ValueAnimator;
import android.app.Dialog;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Account & Cloud Sync management page plus GlassSheet auth/server dialogs. */
final class AccountUi {
    private static final Handler UI_HANDLER = new Handler(Looper.getMainLooper());

    private AccountUi() {}

    static View page(MainActivity a) {
        Ui u = a.u;
        AuthStore store = a.authStore;
        LinearLayout l = a.page("账号与云同步");

        if (!store.isSignedIn()) {
            LinearLayout card = u.card();
            card.addView(u.text("账号未登录", 20, u.ink, true));
            card.addView(u.gap(8));
            card.addView(u.text(
                    "知返核心复习始终离线可用。登录后可多端同步自定义题库（图片按指纹去重）、学习进度、收藏、助记与计划。",
                    14, u.muted, false));
            card.addView(u.gap(16));
            LinearLayout actions = u.row();
            u.weight(actions, u.clearButton("登录", () -> showLoginSheet(a, () -> {
                a.invalidateTabs();
                a.refreshTopPage();
                a.syncEngine.syncNowAsync(r -> {
                    a.toast(r.message);
                    a.invalidateTabs();
                    a.refreshTopPage();
                });
            })));
            actions.addView(u.space(10));
            u.weight(actions, u.button("注册账号", false, () -> showRegisterSheet(a, () -> {
                a.invalidateTabs();
                a.refreshTopPage();
                a.syncEngine.syncNowAsync(r -> {
                    a.toast(r.message);
                    a.invalidateTabs();
                    a.refreshTopPage();
                });
            })));
            card.addView(actions);
            card.addView(u.gap(10));

            LinearLayout forgotRow = u.row();
            u.pad(forgotRow, 6, 10, 6, 10);
            TextView forgotText = u.text("忘记密码？通过邮箱验证码重置", 14, u.blue, false);
            u.weight(forgotRow, forgotText);
            forgotRow.addView(u.icon("right", u.blue, 14));
            Liquid.installGhost(u, forgotRow, 14, 2, 1, () -> showResetPasswordSheet(a, () -> {
                a.invalidateTabs();
                a.refreshTopPage();
                a.syncEngine.syncNowAsync(r -> {
                    a.toast(r.message);
                    a.invalidateTabs();
                    a.refreshTopPage();
                });
            }));
            card.addView(forgotRow);
            LinearLayout srvRow = u.row();
            u.pad(srvRow, 6, 10, 6, 10);
            TextView srvText = u.text("同步服务器：" + store.hostLabel(), 13.5f, u.muted, false);
            srvText.setSingleLine();
            srvText.setEllipsize(android.text.TextUtils.TruncateAt.END);
            u.weight(srvRow, srvText);
            srvRow.addView(u.icon("right", u.muted, 14));
            Liquid.installGhost(u, srvRow, 14, 2, 1, () -> showServerSheet(a));
            card.addView(srvRow);
            l.addView(card);
        } else {
            LinearLayout card = u.card();
            LinearLayout head = u.row();
            String displayName = store.nickname().isEmpty() ? store.email() : store.nickname();
            TextView nameView = u.text(displayName, 20, u.ink, true);
            nameView.setSingleLine();
            nameView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            u.weight(head, nameView);
            head.addView(u.space(8));
            boolean isPro = store.isActivePro(System.currentTimeMillis());
            TextView badge = u.text(isPro ? "会员版" : "免费版", 12, isPro ? u.green : u.blue, true);
            Liquid.installBadge(u, badge, isPro ? u.green : u.blue, 11);
            u.pad(badge, 9, 4, 9, 4);
            head.addView(badge);
            card.addView(head);
            card.addView(u.gap(4));
            card.addView(u.text(store.email(), 14, u.muted, false));
            card.addView(u.gap(10));

            TextView syncStatus = u.text(syncStatusText(store), 13.5f,
                    store.lastSyncError().isEmpty() ? u.muted : u.amber, false);
            syncStatus.setLineSpacing(u.dp(2), 1f);
            card.addView(syncStatus);
            card.addView(u.gap(16));

            boolean[] syncing = {a.syncEngine.isBusy()};
            TextView[] btnRef = new TextView[1];
            TextView[] quotaRef = new TextView[1];
            String initLabel = syncing[0]
                    ? (a.syncEngine.lastProgressText().isEmpty() ? "正在同步..." : a.syncEngine.lastProgressText())
                    : "立即同步题库与进度";
            Consumer<String> onStep = step -> {
                if (syncing[0] && btnRef[0] != null) btnRef[0].setText(step);
            };
            Consumer<SyncEngine.SyncResult> onDone = res -> {
                syncing[0] = false;
                if (btnRef[0] != null) {
                    btnRef[0].setEnabled(true);
                    btnRef[0].setText("立即同步题库与进度");
                }
                syncStatus.setText(syncStatusText(store));
                syncStatus.setTextColor(res.ok ? u.muted : u.amber);
                if (quotaRef[0] != null) quotaRef[0].setText(quotaText(store));
                if (res.ok && u.glass && ValueAnimator.areAnimatorsEnabled()) {
                    FrameLight.illuminate(card, u, true, EdgeBeam.BLUE);
                }
                a.toast(res.message);
                a.invalidateTabs();
            };
            TextView syncBtn = u.clearButton(initLabel, () -> {
                if (syncing[0]) return;
                syncing[0] = true;
                btnRef[0].setText("正在同步...");
                btnRef[0].setEnabled(false);
                a.syncEngine.syncNowAsync(onStep, onDone);
            });
            if (syncing[0]) syncBtn.setEnabled(false);
            btnRef[0] = syncBtn;
            card.addView(syncBtn);
            card.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) {
                    a.syncEngine.observe(onStep, onDone);
                    if (syncing[0] && !a.syncEngine.isBusy()) {
                        syncing[0] = false;
                        btnRef[0].setEnabled(true);
                        btnRef[0].setText("立即同步题库与进度");
                        syncStatus.setText(syncStatusText(store));
                        syncStatus.setTextColor(store.lastSyncError().isEmpty() ? u.muted : u.amber);
                        if (quotaRef[0] != null) quotaRef[0].setText(quotaText(store));
                    }
                }
                @Override public void onViewDetachedFromWindow(View v) {
                    a.syncEngine.unobserve(onDone);
                }
            });
            card.addView(u.gap(10));

            LinearLayout secActions = u.row();
            u.weight(secActions, u.button("修改密码", false, () -> showChangePasswordSheet(a)));
            secActions.addView(u.space(10));
            u.weight(secActions, u.button("退出登录", false, () ->
                    new GlassSheet(a)
                            .setTitle("退出登录？")
                            .setMessage("退出后本机题库与学习记录完整保留，仅停止云端同步。")
                            .setNegativeButton("取消", null)
                            .setPositiveButton("退出登录", (d, w) -> {
                                a.worker.execute(() -> {
                                    if (a.syncEngine != null) a.syncEngine.cancelAllImageDownloads();
                                    a.cloudClient.logout();
                                    a.runOnUiThread(() -> {
                                        if (a.isFinishing() || a.isDestroyed()) return;
                                        a.toast("已退出登录");
                                        a.invalidateTabs();
                                        a.refreshTopPage();
                                    });
                                });
                            })
                            .show()));
            card.addView(secActions);
            l.addView(card);
            l.addView(u.gap(14));

            LinearLayout prefCard = u.card();
            Switch autoToggle = GlassSheet.preference(u, "自动同步进度", store.autoSync());
            autoToggle.setOnCheckedChangeListener((v, checked) -> {
                store.setAutoSync(checked);
                if (checked) a.syncEngine.scheduleAutoSync(false);
            });
            prefCard.addView(autoToggle);
            prefCard.addView(u.gap(4));
            prefCard.addView(u.text("完成练习或切到后台时自动合并进度，断网不影响离线使用。", 13, u.muted, false));
            prefCard.addView(u.gap(10));
            u.rule(prefCard, 0);
            prefCard.addView(u.gap(10));
            TextView quotaView = u.text(quotaText(store), 13, u.muted, false);
            quotaView.setFontFeatureSettings("tnum");
            quotaRef[0] = quotaView;
            prefCard.addView(quotaView);
            prefCard.addView(u.gap(10));
            u.rule(prefCard, 0);
            prefCard.addView(u.gap(6));
            LinearLayout manageRow = u.row();
            manageRow.setGravity(Gravity.CENTER_VERTICAL);
            u.pad(manageRow, 6, 10, 6, 10);
            LinearLayout manageText = u.col();
            manageText.addView(u.text("管理云端题库", 15, u.ink, true));
            manageText.addView(u.gap(3));
            manageText.addView(u.text("查看已备份题库、下载到本机或自主删除释放空间", 12.5f, u.muted, false));
            u.weight(manageRow, manageText);
            manageRow.addView(u.space(8));
            manageRow.addView(u.icon("right", u.muted, 14));
            Liquid.installGhost(u, manageRow, 14, 2, 1, () -> a.open(() -> cloudCoursesPage(a)));
            prefCard.addView(manageRow);
            l.addView(prefCard);

            // Refresh latest cloud storage & quota silently when opening the account page.
            a.worker.execute(() -> {
                try {
                    a.cloudClient.me();
                    a.runOnUiThread(() -> {
                        if (a.isFinishing() || a.isDestroyed() || !quotaView.isAttachedToWindow()) return;
                        quotaView.setText(quotaText(store));
                    });
                } catch (Exception ignored) {
                    // Keep cached quota summary if offline.
                }
            });
        }

        l.addView(u.gap(14));
        l.addView(u.text(
                "云端同步自定义题库（含去重图片）、进度、收藏、助记与计划；内置示例仅同步进度，AI API Key 与本机草稿永不上传。",
                13, u.muted, false));
        if (store.isSignedIn()) {
            l.addView(u.gap(16));
            LinearLayout dangerCard = u.card();
            LinearLayout delRow = u.row();
            delRow.setGravity(Gravity.CENTER_VERTICAL);
            u.pad(delRow, 6, 8, 6, 8);
            LinearLayout delTextCol = u.col();
            delTextCol.addView(u.text("注销云端账号", 15, u.red, true));
            delTextCol.addView(u.gap(3));
            delTextCol.addView(u.text("永久清除云端题库、图片与进度，本机数据保留", 12.5f, u.muted, false));
            u.weight(delRow, delTextCol);
            delRow.addView(u.space(8));
            delRow.addView(u.icon("right", u.red, 14));
            Liquid.installGhost(u, delRow, 14, 2, 1, () -> showDeleteAccountSheet(a, () -> {
                if (a.syncEngine != null) a.syncEngine.cancelAllImageDownloads();
                a.invalidateTabs();
                a.refreshTopPage();
            }));
            dangerCard.addView(delRow);
            l.addView(dangerCard);
        }
        return a.pageScroll(l);
    }

    static View cloudCoursesPage(MainActivity a) {
        Ui u = a.u;
        AuthStore store = a.authStore;
        LinearLayout l = a.page("云端题库");

        LinearLayout summaryCard = u.card();
        TextView quotaView = u.text(quotaText(store), 13, u.ink, true);
        quotaView.setFontFeatureSettings("tnum");
        summaryCard.addView(quotaView);
        summaryCard.addView(u.gap(6));
        summaryCard.addView(u.text(
                "点击云端题库可下载到本机或自主删除；删除后自动回收无引用图片并立即释放空间。",
                13, u.muted, false));
        l.addView(summaryCard);
        l.addView(u.gap(14));

        LinearLayout listCard = u.card();
        renderCloudManagerList(a, listCard, quotaView);
        l.addView(listCard);

        a.syncEngine.refreshCloudCoursesAsync(() -> {
            if (listCard.isAttachedToWindow()) renderCloudManagerList(a, listCard, quotaView);
        });
        a.worker.execute(() -> {
            try {
                a.cloudClient.me();
                a.runOnUiThread(() -> {
                    if (a.isFinishing() || a.isDestroyed() || !quotaView.isAttachedToWindow()) return;
                    quotaView.setText(quotaText(store));
                });
            } catch (Exception ignored) {
                // Keep cached quota summary if offline.
            }
        });
        return a.pageScroll(l);
    }

    private static void renderCloudManagerList(MainActivity a, LinearLayout card, TextView quotaView) {
        Ui u = a.u;
        AuthStore store = a.authStore;
        card.removeAllViews();
        org.json.JSONArray cached = store.cachedCloudCourses();
        java.util.List<JSONObject> items = new java.util.ArrayList<>();
        for (int i = 0; i < cached.length(); i++) {
            JSONObject item = cached.optJSONObject(i);
            if (item == null) continue;
            String cid = item.optString("courseId", "");
            if (cid.isEmpty() || cid.equals(a.files.bundledId)) continue;
            items.add(item);
        }
        if (items.isEmpty()) {
            card.addView(u.text("云端暂无自定义题库备份", 15, u.ink, true));
            card.addView(u.gap(4));
            card.addView(u.text("在「我的题库」导入并同步后，云端备份将显示在这里。", 13, u.muted, false));
            return;
        }
        LinearLayout list = u.col();
        Runnable refreshLocalView = () -> {
            if (quotaView.isAttachedToWindow()) quotaView.setText(quotaText(store));
            if (card.isAttachedToWindow()) renderCloudManagerList(a, card, quotaView);
        };
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) u.rule(list, 0);
            JSONObject item = items.get(i);
            String cid = item.optString("courseId", "");
            String title = item.optString("title", cid);
            int qCnt = item.optInt("questionCount", 0);
            int imgCnt = item.optInt("imageCount", 0);
            boolean isLocal = a.prefs.contains("course." + cid);

            LinearLayout r = u.row();
            r.setGravity(Gravity.CENTER_VERTICAL);
            u.pad(r, 8, 12, 8, 12);
            LinearLayout t = u.col();
            t.addView(u.text(title, 16, u.ink, true));
            t.addView(u.gap(4));
            t.addView(u.text(
                    qCnt + " 题  ·  " + imgCnt + " 张图  ·  " + (isLocal ? "本机已有" : "仅在云端"),
                    13, isLocal ? u.muted : u.blue, false));
            u.weight(r, t);
            r.addView(u.icon("right", u.muted, 16));

            Runnable openSheet = () -> {
                if (!isLocal) {
                    new GlassSheet(a).setTitle(title)
                            .setItems(new String[]{"下载到本机", "从云端删除"}, (d, w) -> {
                                if (w == 0) a.files.downloadCloudCourse(cid, title);
                                else a.files.confirmDeleteCloudBackup(cid, title, false, refreshLocalView);
                            }).show();
                } else {
                    new GlassSheet(a).setTitle(title)
                            .setItems(new String[]{"仅删除云端备份（保留本机）", "立即同步更新到云端"}, (d, w) -> {
                                if (w == 0) a.files.confirmDeleteCloudBackup(cid, title, true, refreshLocalView);
                                else a.files.uploadCourseWithProgress(cid, title);
                            }).show();
                }
            };
            Liquid.installGhost(u, r, 16, 0, 2, openSheet);
            r.setLongClickable(true);
            r.setOnLongClickListener(v -> {
                v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                openSheet.run();
                return true;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            lp.leftMargin = -u.dp(8);
            lp.rightMargin = -u.dp(8);
            list.addView(r, lp);
        }
        card.addView(list);
    }

    private static String quotaText(AuthStore store) {
        String text = "云端空间：已用 " + formatBytes(store.storageUsedBytes())
                + " / " + formatBytes(store.storageQuotaBytes())
                + " · 题库 " + store.courseCount() + " / " + store.maxCourses()
                + " · 进度 " + store.progressCount() + " 门";
        return text;
    }

    private static String syncStatusText(AuthStore store) {
        String err = store.lastSyncError();
        long ts = store.lastSyncAt();
        if (!err.isEmpty()) return "上次同步未完成：" + err;
        if (ts <= 0L) return "尚未同步，点击下方按钮立即同步题库与进度。";
        SimpleDateFormat fmt = new SimpleDateFormat("M月d日 HH:mm", Locale.CHINA);
        String suffix = store.hasAnyDirty() ? " · 有本地新改动待同步" : " · 已是最新";
        return "上次同步：" + fmt.format(new Date(ts)) + suffix;
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024L) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb);
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }

    private static EditText styledInput(MainActivity a, String initial, String hint, int inputType) {
        Ui u = a.u;
        EditText e = new EditText(a);
        e.setText(initial == null ? "" : initial);
        e.setHint(hint);
        e.setTextSize(15);
        e.setTextColor(u.ink);
        e.setHintTextColor(u.muted);
        e.setInputType(inputType);
        e.setSingleLine(true);
        e.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        e.setBackground(u.well(16));
        u.pad(e, 14, 11, 14, 11);
        return e;
    }

    private static Dialog newSheetDialog(MainActivity a) {
        Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        return d;
    }

    private static TextView errorLabel(Ui u) {
        TextView t = u.text("", 13, u.red, false);
        t.setLineSpacing(u.dp(2), 1f);
        t.setVisibility(View.GONE);
        return t;
    }

    private static void showError(TextView errView, String msg) {
        errView.setText(msg == null || msg.trim().isEmpty() ? "操作失败，请稍后重试。" : msg.trim());
        errView.setVisibility(View.VISIBLE);
    }

    private static <T> void runAsync(
            MainActivity a,
            Dialog dialog,
            Callable<T> task,
            Consumer<T> onSuccess,
            Consumer<Exception> onError
    ) {
        a.worker.execute(() -> {
            T result = null;
            Exception error = null;
            try {
                result = task.call();
            } catch (Exception e) {
                error = e;
            }
            final T okVal = result;
            final Exception failErr = error;
            a.runOnUiThread(() -> {
                if (a.isFinishing() || a.isDestroyed() || !dialog.isShowing()) return;
                if (failErr == null) onSuccess.accept(okVal);
                else onError.accept(failErr);
            });
        });
    }

    private static void startCountdown(TextView btn, Dialog dialog, int seconds, Runnable[] holder) {
        stopCountdown(holder);
        final int[] left = {Math.max(1, seconds)};
        btn.setEnabled(false);
        Runnable tick = new Runnable() {
            @Override public void run() {
                if (!dialog.isShowing()) return;
                if (left[0] <= 0) {
                    btn.setEnabled(true);
                    btn.setText("获取验证码");
                    holder[0] = null;
                    return;
                }
                btn.setText(left[0] + " 秒后重试");
                left[0]--;
                UI_HANDLER.postDelayed(this, 1000L);
            }
        };
        holder[0] = tick;
        tick.run();
    }

    private static void stopCountdown(Runnable[] holder) {
        if (holder != null && holder[0] != null) {
            UI_HANDLER.removeCallbacks(holder[0]);
            holder[0] = null;
        }
    }

    private static void showServerSheet(MainActivity a) {
        EditText urlField = styledInput(a, a.authStore.baseUrl(), "https://your-sync-server.example.com",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        new GlassSheet(a)
                .setTitle("配置同步服务器")
                .setMessage("输入自建知返云同步服务地址（须以 https:// 开头），留空则仅离线使用。")
                .setView(urlField)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (d, w) -> {
                    try {
                        a.authStore.setBaseUrl(urlField.getText().toString());
                        a.toast(a.authStore.isServerConfigured() ? "已保存同步服务器地址" : "已清除同步服务器地址");
                        a.refreshTopPage();
                    } catch (IllegalArgumentException ex) {
                        a.toast(ex.getMessage());
                    }
                })
                .show();
    }

    static void showLoginSheet(MainActivity a, Runnable onSuccess) {
        Ui u = a.u;
        Dialog dialog = newSheetDialog(a);
        LinearLayout card = u.col();
        u.pad(card, 18, 18, 18, 18);
        card.addView(u.text("登录知返账号", 19, u.ink, true));
        card.addView(u.gap(12));

        EditText emailInput = styledInput(a, a.authStore.email(), "邮箱地址",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        EditText pwInput = styledInput(a, "", "密码",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        card.addView(emailInput, MATCH_PARENT, WRAP_CONTENT);
        card.addView(u.gap(10));
        card.addView(pwInput, MATCH_PARENT, WRAP_CONTENT);
        card.addView(u.gap(8));
        TextView err = errorLabel(u);
        card.addView(err);
        card.addView(u.gap(12));

        boolean[] busy = {false};
        TextView[] submitRef = new TextView[1];
        LinearLayout actions = u.row();
        u.weight(actions, u.button("取消", false, dialog::dismiss));
        actions.addView(u.space(10));
        TextView submit = u.clearButton("登录", () -> {
            if (busy[0]) return;
            String email = emailInput.getText().toString().trim();
            String pw = pwInput.getText().toString();
            if (email.isEmpty() || !email.contains("@")) { showError(err, "请输入有效的邮箱地址。"); return; }
            if (pw.isEmpty()) { showError(err, "请输入密码。"); return; }
            err.setVisibility(View.GONE);
            busy[0] = true;
            submitRef[0].setText("登录中...");
            submitRef[0].setEnabled(false);
            runAsync(a, dialog, () -> a.cloudClient.login(email, pw), res -> {
                dialog.dismiss();
                a.toast("登录成功");
                if (onSuccess != null) onSuccess.run();
            }, ex -> {
                busy[0] = false;
                submitRef[0].setEnabled(true);
                submitRef[0].setText("登录");
                showError(err, ex.getMessage());
            });
        });
        submitRef[0] = submit;
        u.weight(actions, submit);
        card.addView(actions);
        GlassSheet.present(dialog, u, card, true);
    }

    static void showRegisterSheet(MainActivity a, Runnable onSuccess) {
        Ui u = a.u;
        Dialog dialog = newSheetDialog(a);
        LinearLayout card = u.col();
        u.pad(card, 18, 18, 18, 18);
        card.addView(u.text("注册知返账号", 19, u.ink, true));
        card.addView(u.gap(12));

        EditText emailInput = styledInput(a, "", "邮箱地址",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        EditText nickInput = styledInput(a, "", "昵称（可选）", InputType.TYPE_CLASS_TEXT);
        EditText pwInput = styledInput(a, "", "密码（8 位以上）",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText inviteInput = styledInput(a, "", "邀请码",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        EditText codeInput = styledInput(a, "", "6 位邮箱验证码", InputType.TYPE_CLASS_NUMBER);

        LinearLayout codeRow = u.row();
        codeRow.addView(codeInput, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.2f));
        codeRow.addView(u.space(8));
        Runnable[] timerHolder = new Runnable[1];
        TextView[] sendRef = new TextView[1];
        TextView err = errorLabel(u);
        boolean[] requireInvite = {true};
        boolean[] requireCode = {true};

        TextView sendBtn = u.button("获取验证码", false, () -> {
            String email = emailInput.getText().toString().trim();
            String invite = inviteInput.getText().toString().trim();
            if (email.isEmpty() || !email.contains("@")) { showError(err, "请先输入有效的邮箱地址。"); return; }
            if (requireInvite[0] && invite.isEmpty()) { showError(err, "请先填写邀请码。"); return; }
            err.setVisibility(View.GONE);
            sendRef[0].setEnabled(false);
            sendRef[0].setText("发送中...");
            runAsync(a, dialog, () -> a.cloudClient.sendCode(email, "register", invite), res -> {
                a.toast("验证码已发送，请查收邮箱（含垃圾箱）");
                startCountdown(sendRef[0], dialog, res.optInt("cooldownSec", 60), timerHolder);
            }, ex -> {
                if (ex instanceof CloudClient.CloudException
                        && ((CloudClient.CloudException) ex).retryAfterSec > 0) {
                    startCountdown(sendRef[0], dialog, ((CloudClient.CloudException) ex).retryAfterSec, timerHolder);
                } else {
                    sendRef[0].setEnabled(true);
                    sendRef[0].setText("获取验证码");
                }
                showError(err, ex.getMessage());
            });
        });
        sendRef[0] = sendBtn;
        codeRow.addView(sendBtn, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));

        card.addView(emailInput, MATCH_PARENT, WRAP_CONTENT);
        card.addView(u.gap(8));
        card.addView(nickInput, MATCH_PARENT, WRAP_CONTENT);
        card.addView(u.gap(8));
        card.addView(pwInput, MATCH_PARENT, WRAP_CONTENT);
        View inviteGap = u.gap(8);
        card.addView(inviteGap);
        card.addView(inviteInput, MATCH_PARENT, WRAP_CONTENT);
        View codeGap = u.gap(8);
        card.addView(codeGap);
        card.addView(codeRow, MATCH_PARENT, WRAP_CONTENT);
        card.addView(u.gap(8));
        card.addView(err);
        card.addView(u.gap(12));

        boolean[] busy = {false};
        TextView[] submitRef = new TextView[1];
        LinearLayout actions = u.row();
        u.weight(actions, u.button("取消", false, dialog::dismiss));
        actions.addView(u.space(10));
        TextView submit = u.clearButton("注册并登录", () -> {
            if (busy[0]) return;
            String email = emailInput.getText().toString().trim();
            String nick = nickInput.getText().toString().trim();
            String pw = pwInput.getText().toString();
            String invite = inviteInput.getText().toString().trim();
            String code = codeInput.getText().toString().trim();
            if (email.isEmpty() || !email.contains("@")) { showError(err, "请输入有效的邮箱地址。"); return; }
            if (pw.length() < 8) { showError(err, "密码长度至少需要 8 位。"); return; }
            if (requireInvite[0] && invite.isEmpty()) { showError(err, "请填写邀请码。"); return; }
            if (requireCode[0] && !code.matches("\\d{6}")) { showError(err, "请输入 6 位数字验证码。"); return; }
            err.setVisibility(View.GONE);
            busy[0] = true;
            submitRef[0].setText("注册中...");
            submitRef[0].setEnabled(false);
            runAsync(a, dialog, () -> a.cloudClient.register(email, pw, nick, invite, code), res -> {
                dialog.dismiss();
                a.toast("注册成功");
                if (onSuccess != null) onSuccess.run();
            }, ex -> {
                busy[0] = false;
                submitRef[0].setEnabled(true);
                submitRef[0].setText("注册并登录");
                showError(err, ex.getMessage());
            });
        });
        submitRef[0] = submit;
        u.weight(actions, submit);
        card.addView(actions);

        dialog.setOnDismissListener(d -> stopCountdown(timerHolder));
        GlassSheet.present(dialog, u, card, true);

        // Dynamically adapt invite/verification fields to live server policy.
        runAsync(a, dialog, () -> a.cloudClient.health(), health -> {
            requireInvite[0] = health.optBoolean("inviteRequired", true);
            requireCode[0] = health.optBoolean("emailVerificationRequired", true);
            inviteGap.setVisibility(requireInvite[0] ? View.VISIBLE : View.GONE);
            inviteInput.setVisibility(requireInvite[0] ? View.VISIBLE : View.GONE);
            codeGap.setVisibility(requireCode[0] ? View.VISIBLE : View.GONE);
            codeRow.setVisibility(requireCode[0] ? View.VISIBLE : View.GONE);
        }, ex -> {
            // Keep default visible fields if offline during sheet open.
        });
    }

    static void showResetPasswordSheet(MainActivity a, Runnable onSuccess) {
        Ui u = a.u;
        Dialog dialog = newSheetDialog(a);
        LinearLayout card = u.col();
        u.pad(card, 18, 18, 18, 18);
        card.addView(u.text("重置密码", 19, u.ink, true));
        card.addView(u.gap(12));

        EditText emailInput = styledInput(a, a.authStore.email(), "注册邮箱",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        EditText codeInput = styledInput(a, "", "6 位邮箱验证码", InputType.TYPE_CLASS_NUMBER);
        EditText pwInput = styledInput(a, "", "新密码（8 位以上）",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout codeRow = u.row();
        codeRow.addView(codeInput, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.2f));
        codeRow.addView(u.space(8));
        Runnable[] timerHolder = new Runnable[1];
        TextView[] sendRef = new TextView[1];
        TextView err = errorLabel(u);

        TextView sendBtn = u.button("获取验证码", false, () -> {
            String email = emailInput.getText().toString().trim();
            if (email.isEmpty() || !email.contains("@")) { showError(err, "请先输入注册邮箱。"); return; }
            err.setVisibility(View.GONE);
            sendRef[0].setEnabled(false);
            sendRef[0].setText("发送中...");
            runAsync(a, dialog, () -> a.cloudClient.sendCode(email, "reset_password", ""), res -> {
                a.toast("重置验证码已发送，请查收邮箱");
                startCountdown(sendRef[0], dialog, res.optInt("cooldownSec", 60), timerHolder);
            }, ex -> {
                if (ex instanceof CloudClient.CloudException
                        && ((CloudClient.CloudException) ex).retryAfterSec > 0) {
                    startCountdown(sendRef[0], dialog, ((CloudClient.CloudException) ex).retryAfterSec, timerHolder);
                } else {
                    sendRef[0].setEnabled(true);
                    sendRef[0].setText("获取验证码");
                }
                showError(err, ex.getMessage());
            });
        });
        sendRef[0] = sendBtn;
        codeRow.addView(sendBtn, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));

        card.addView(emailInput, MATCH_PARENT, WRAP_CONTENT);
        card.addView(u.gap(8));
        card.addView(codeRow, MATCH_PARENT, WRAP_CONTENT);
        card.addView(u.gap(8));
        card.addView(pwInput, MATCH_PARENT, WRAP_CONTENT);
        card.addView(u.gap(8));
        card.addView(err);
        card.addView(u.gap(12));

        boolean[] busy = {false};
        TextView[] submitRef = new TextView[1];
        LinearLayout actions = u.row();
        u.weight(actions, u.button("取消", false, dialog::dismiss));
        actions.addView(u.space(10));
        TextView submit = u.clearButton("确认重置", () -> {
            if (busy[0]) return;
            String email = emailInput.getText().toString().trim();
            String code = codeInput.getText().toString().trim();
            String pw = pwInput.getText().toString();
            if (email.isEmpty() || !email.contains("@")) { showError(err, "请输入注册邮箱。"); return; }
            if (!code.matches("\\d{6}")) { showError(err, "请输入 6 位数字验证码。"); return; }
            if (pw.length() < 8) { showError(err, "新密码至少需要 8 位。"); return; }
            err.setVisibility(View.GONE);
            busy[0] = true;
            submitRef[0].setText("提交中...");
            submitRef[0].setEnabled(false);
            runAsync(a, dialog, () -> a.cloudClient.resetPassword(email, code, pw), res -> {
                dialog.dismiss();
                a.toast("密码已重置并登录");
                if (onSuccess != null) onSuccess.run();
            }, ex -> {
                busy[0] = false;
                submitRef[0].setEnabled(true);
                submitRef[0].setText("确认重置");
                showError(err, ex.getMessage());
            });
        });
        submitRef[0] = submit;
        u.weight(actions, submit);
        card.addView(actions);

        dialog.setOnDismissListener(d -> stopCountdown(timerHolder));
        GlassSheet.present(dialog, u, card, true);
    }

    static void showChangePasswordSheet(MainActivity a) {
        Ui u = a.u;
        Dialog dialog = newSheetDialog(a);
        LinearLayout card = u.col();
        u.pad(card, 18, 18, 18, 18);
        card.addView(u.text("修改密码", 19, u.ink, true));
        card.addView(u.gap(6));
        card.addView(u.text("修改后其他已登录设备将立即失效并需重新登录。", 13, u.muted, false));
        card.addView(u.gap(12));

        EditText oldInput = styledInput(a, "", "当前密码",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText newInput = styledInput(a, "", "新密码（8 位以上）",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        card.addView(oldInput, MATCH_PARENT, WRAP_CONTENT);
        card.addView(u.gap(8));
        card.addView(newInput, MATCH_PARENT, WRAP_CONTENT);
        card.addView(u.gap(8));
        TextView err = errorLabel(u);
        card.addView(err);
        card.addView(u.gap(12));

        boolean[] busy = {false};
        TextView[] submitRef = new TextView[1];
        LinearLayout actions = u.row();
        u.weight(actions, u.button("取消", false, dialog::dismiss));
        actions.addView(u.space(10));
        TextView submit = u.clearButton("保存新密码", () -> {
            if (busy[0]) return;
            String oldPw = oldInput.getText().toString();
            String newPw = newInput.getText().toString();
            if (oldPw.isEmpty()) { showError(err, "请输入当前密码。"); return; }
            if (newPw.length() < 8) { showError(err, "新密码至少需要 8 位。"); return; }
            err.setVisibility(View.GONE);
            busy[0] = true;
            submitRef[0].setText("提交中...");
            submitRef[0].setEnabled(false);
            runAsync(a, dialog, () -> a.cloudClient.changePassword(oldPw, newPw), res -> {
                dialog.dismiss();
                a.toast("密码已更新");
            }, ex -> {
                busy[0] = false;
                submitRef[0].setEnabled(true);
                submitRef[0].setText("保存新密码");
                showError(err, ex.getMessage());
            });
        });
        submitRef[0] = submit;
        u.weight(actions, submit);
        card.addView(actions);
        GlassSheet.present(dialog, u, card, true);
    }

    static void showDeleteAccountSheet(MainActivity a, Runnable onDeleted) {
        Ui u = a.u;
        Dialog dialog = newSheetDialog(a);
        LinearLayout card = u.col();
        u.pad(card, 18, 18, 18, 18);
        card.addView(u.text("注销云端账号", 19, u.red, true));
        card.addView(u.gap(6));
        card.addView(u.text("此操作不可恢复，将永久删除云端进度与图片；本机题库与本地学习记录仍会保留。", 13.5f, u.muted, false));
        card.addView(u.gap(12));

        EditText pwInput = styledInput(a, "", "输入当前密码确认注销",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        card.addView(pwInput, MATCH_PARENT, WRAP_CONTENT);
        card.addView(u.gap(8));
        TextView err = errorLabel(u);
        card.addView(err);
        card.addView(u.gap(12));

        boolean[] busy = {false};
        TextView[] submitRef = new TextView[1];
        LinearLayout actions = u.row();
        u.weight(actions, u.button("取消", false, dialog::dismiss));
        actions.addView(u.space(10));
        TextView submit = u.button("确认注销", false, () -> {
            if (busy[0]) return;
            String pw = pwInput.getText().toString();
            if (pw.isEmpty()) { showError(err, "请输入当前密码。"); return; }
            err.setVisibility(View.GONE);
            busy[0] = true;
            submitRef[0].setText("注销中...");
            submitRef[0].setEnabled(false);
            runAsync(a, dialog, () -> {
                a.cloudClient.deleteAccount(pw);
                return Boolean.TRUE;
            }, ok -> {
                dialog.dismiss();
                a.toast("云端账号已注销");
                if (onDeleted != null) onDeleted.run();
            }, ex -> {
                busy[0] = false;
                submitRef[0].setEnabled(true);
                submitRef[0].setText("确认注销");
                showError(err, ex.getMessage());
            });
        });
        submit.setTextColor(u.red);
        submitRef[0] = submit;
        u.weight(actions, submit);
        card.addView(actions);
        GlassSheet.present(dialog, u, card, true);
    }
}
