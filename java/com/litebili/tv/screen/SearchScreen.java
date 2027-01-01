package com.litebili.tv.screen;

import android.content.Context;
import android.graphics.drawable.StateListDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.litebili.tv.MainActivity;
import com.litebili.tv.core.Api;
import com.litebili.tv.core.Core;
import com.litebili.tv.core.Prefs;
import com.litebili.tv.core.Ui;
import com.litebili.tv.ui.ChipBar;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 搜索页：输入框 + 搜索历史 + 热门搜索（没有键盘也能用遥控器搜）。 */
public class SearchScreen extends BaseScreen {
    private EditText edit;
    private TextView historyTitle;
    private ChipBar historyBar, hotBar;
    private List<String> hot = new ArrayList<String>(Arrays.asList("哔哩哔哩", "音乐", "游戏", "知识", "影视", "美食"));

    public SearchScreen(MainActivity a) {
        super(a);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        root.addView(box, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.u(56), Ui.u(22), Ui.u(56), Ui.u(6));

        edit = new EditText(a);
        edit.setSingleLine(true);
        edit.setHint("输入关键词搜索（遥控器 / 外接键盘）");
        edit.setTextSize(TypedValue.COMPLEX_UNIT_PX, 26 * Ui.S);
        edit.setTextColor(Ui.TEXT);
        edit.setHintTextColor(Ui.DIM);
        edit.setBackground(editBg());
        edit.setPadding(Ui.u(26), 0, Ui.u(26), 0);
        edit.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        edit.setInputType(InputType.TYPE_CLASS_TEXT);
        edit.setLayoutParams(new LinearLayout.LayoutParams(0, Ui.u(64), 1f));
        edit.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE
                        || (event != null && event.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER)) {
                    doSearch(edit.getText().toString());
                    return true;
                }
                return false;
            }
        });
        row.addView(edit);

        TextView btn = Ui.text(a, "搜索", 26, Ui.WHITE, true);
        btn.setGravity(Gravity.CENTER);
        btn.setBackground(Ui.btnBg());
        Ui.focusable(btn);
        btn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { doSearch(edit.getText().toString()); }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Ui.u(150), Ui.u(64));
        blp.leftMargin = Ui.u(16);
        row.addView(btn, blp);
        Ui.scaleOnFocus(btn, 1.03f);
        box.addView(row);

        historyTitle = Ui.text(a, "搜索历史", 22, Ui.DIM);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hlp.leftMargin = Ui.u(80);
        hlp.topMargin = Ui.u(22);
        box.addView(historyTitle, hlp);

        historyBar = new ChipBar(a);
        historyBar.setOnSelect(new ChipBar.OnSelect() {
            @Override public void onSelect(int index, String text) {
                int hSize = Prefs.searchHistory().size();
                if (index == hSize) {
                    Prefs.clearSearchHistory();
                    refreshHistory();
                    Ui.toast(act, "已清空搜索历史");
                    focusDefault();
                } else {
                    edit.setText(text);
                    doSearch(text);
                }
            }
        });
        box.addView(historyBar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView hotTitle = Ui.text(a, "热门搜索", 22, Ui.DIM);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = Ui.u(80);
        tlp.topMargin = Ui.u(16);
        box.addView(hotTitle, tlp);

        hotBar = new ChipBar(a);
        hotBar.setOnSelect(new ChipBar.OnSelect() {
            @Override public void onSelect(int index, String text) {
                edit.setText(text);
                doSearch(text);
            }
        });
        box.addView(hotBar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView note = Ui.text(a, "提示：先搜索一次，关键词会自动记入“搜索历史”，以后用遥控器直接选就能看。", 20, Ui.DIM);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        nlp.leftMargin = Ui.u(80);
        nlp.topMargin = Ui.u(20);
        box.addView(note, nlp);

        refreshHistory();
        hotBar.setItems(hot, -1);
        Core.async(() -> Api.hotSearch(), new Core.Done<List<String>>() {
            @Override public void ok(List<String> list) {
                if (list != null && !list.isEmpty()) {
                    hot = list;
                    hotBar.setItems(hot, -1);
                }
            }
        }, null);
    }

    private StateListDrawable editBg() {
        StateListDrawable sd = new StateListDrawable();
        sd.addState(new int[]{android.R.attr.state_focused}, Ui.roundStroke(Ui.FOCUS_BG, 12, 2.5f, Ui.PINK));
        sd.addState(new int[]{}, Ui.round(Ui.CARD, 12));
        return sd;
    }

    private void refreshHistory() {
        List<String> hs = Prefs.searchHistory();
        boolean empty = hs.isEmpty();
        historyTitle.setVisibility(empty ? View.GONE : View.VISIBLE);
        historyBar.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (empty) {
            historyBar.setItems(new ArrayList<String>(), -1);
        } else {
            List<String> items = new ArrayList<String>(hs);
            items.add("清空历史");
            historyBar.setItems(items, -1);
        }
    }

    private void focusDefault() {
        if (historyBar.getVisibility() == View.VISIBLE && historyBar.chipAt(0) != null) {
            historyBar.chipAt(0).requestFocus();
        } else if (hotBar.chipAt(0) != null) {
            hotBar.chipAt(0).requestFocus();
        } else {
            edit.requestFocus();
        }
    }

    private void doSearch(String kw) {
        if (kw == null) return;
        kw = kw.trim();
        if (kw.isEmpty()) {
            Ui.toast(act, "请先输入关键词");
            edit.requestFocus();
            return;
        }
        Prefs.addSearchHistory(kw);
        edit.setText(kw);
        try {
            InputMethodManager imm = (InputMethodManager) act.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(edit.getWindowToken(), 0);
        } catch (Exception ignored) { }
        refreshHistory();
        act.push(new SearchResultScreen(act, kw), "搜索：" + kw);
    }

    @Override public void onResume() {
        super.onResume();
        refreshHistory();
    }

    @Override public View defaultFocus() {
        List<String> hs = Prefs.searchHistory();
        if (!hs.isEmpty() && historyBar.chipAt(0) != null) return historyBar.chipAt(0);
        if (hotBar.chipAt(0) != null) return hotBar.chipAt(0);
        return edit;
    }

    @Override public String hint() {
        return "OK 确认/输入   ↑ 回到输入框   方向键 选择历史或热搜   返回 退出";
    }
}
