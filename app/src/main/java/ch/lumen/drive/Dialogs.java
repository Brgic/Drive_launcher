package ch.lumen.drive;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.widget.AbsListView;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Dialoge im Material-3-Expressive-Look: grosse runde Fläche in der Palette der Akzentfarbe,
 * Titel in Roboto Flex, Knöpfe als Text in der Primärfarbe (ohne Versalien), Eingabefelder und
 * Häkchen in der Primärfarbe. Wirkt auch auf Listeneinträge, die erst beim Scrollen entstehen.
 */
final class Dialogs extends AlertDialog.Builder {

    Dialogs(Context c) {
        super(c, Ui.night ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert);
    }

    @Override
    public AlertDialog create() {
        final AlertDialog d = super.create();
        Window w = d.getWindow();
        if (w != null) {
            GradientDrawable bg = Ui.round(Ui.cardHi, 28);
            w.setBackgroundDrawable(new InsetDrawable(bg, Ui.dp(12)));
            final View decor = w.getDecorView();
            final Set<View> done = Collections.newSetFromMap(new WeakHashMap<View, Boolean>());
            decor.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
                @Override
                public void onGlobalLayout() {
                    style(decor, done);
                }
            });
        }
        return d;
    }

    private static void style(View v, Set<View> done) {
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            if (v instanceof ListView && !done.contains(v)) {
                ListView lv = (ListView) v;
                lv.setDivider(null);
                lv.setSelector(new android.graphics.drawable.ColorDrawable(0));
                lv.setBackgroundColor(0);
                lv.setOverScrollMode(View.OVER_SCROLL_NEVER);
            }
            if (!done.contains(v) && !(v instanceof AbsListView)) v.setBackground(null);
            done.add(v);
            for (int i = 0; i < g.getChildCount(); i++) style(g.getChildAt(i), done);
            return;
        }
        if (done.contains(v)) return;
        done.add(v);
        if (v instanceof Button) {
            Button b = (Button) v;
            b.setAllCaps(false);
            b.setTextColor(Ui.primary);
            b.setTypeface(Ui.flex(650, 100));
            b.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            b.setBackground(Ui.pressable(0x00000000, 20));
            b.setPadding(Ui.dp(16), 0, Ui.dp(16), 0);
        } else if (v instanceof CheckBox) {
            CheckBox cb = (CheckBox) v;
            cb.setButtonTintList(ColorStateList.valueOf(Ui.primary));
            cb.setTextColor(Ui.text);
            cb.setTypeface(Ui.flex(500, 100));
        } else if (v instanceof EditText) {
            EditText e = (EditText) v;
            e.setTextColor(Ui.text);
            e.setHintTextColor(Ui.textFaint);
            e.setBackgroundTintList(ColorStateList.valueOf(Ui.primary));
            e.setHighlightColor(Ui.withAlpha(Ui.primary, 0x55));
            e.setTypeface(Ui.flex(450, 100));
        } else if (v instanceof CompoundButton) {
            ((CompoundButton) v).setButtonTintList(ColorStateList.valueOf(Ui.primary));
        } else if (v instanceof TextView) {
            TextView t = (TextView) v;
            if (t.getId() == android.R.id.title || isTitle(t)) {
                t.setTextColor(Ui.text);
                t.setTypeface(Ui.flex(650, 108));
                t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 22);
            } else if (t.getId() == android.R.id.message) {
                t.setTextColor(Ui.textDim);
                t.setTypeface(Ui.flex(420, 100));
                t.setLineSpacing(0, 1.15f);
            } else if (t.getBackground() == null || t.getId() == android.R.id.text1 || t.getId() == android.R.id.text2) {
                // Listeneinträge (setItems, Auswahllisten)
                t.setTextColor(t.getId() == android.R.id.text2 ? Ui.textDim : Ui.text);
                t.setTypeface(Ui.flex(480, 100));
                if (t.getParent() instanceof AbsListView) {
                    t.setBackground(Ui.pressable(0x00000000, 16));
                }
            }
        }
    }

    private static boolean isTitle(TextView t) {
        try {
            String n = t.getResources().getResourceEntryName(t.getId());
            return "alertTitle".equals(n);
        } catch (Exception e) {
            return false;
        }
    }
}
