package com.shabeebsara.plinth;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.shabeebsara.plinth.edit.Cleanup;
import com.shabeebsara.plinth.edit.Editor;
import com.shabeebsara.plinth.edit.FaceBuilder;
import com.shabeebsara.plinth.edit.Ops;
import com.shabeebsara.plinth.geom.Mat4;
import com.shabeebsara.plinth.geom.Vec3;
import com.shabeebsara.plinth.io.DaeExporter;
import com.shabeebsara.plinth.io.DaeImporter;
import com.shabeebsara.plinth.io.DxfIO;
import com.shabeebsara.plinth.io.MeshFormats;
import com.shabeebsara.plinth.io.SceneIO;
import com.shabeebsara.plinth.model.ComponentDef;
import com.shabeebsara.plinth.model.Face;
import com.shabeebsara.plinth.model.Instance;
import com.shabeebsara.plinth.model.Material;
import com.shabeebsara.plinth.model.Scene;
import com.shabeebsara.plinth.model.Tag;
import com.shabeebsara.plinth.model.Units;
import com.shabeebsara.plinth.tools.DrawTools;
import com.shabeebsara.plinth.tools.ModifyTools;
import com.shabeebsara.plinth.tools.OtherTools;
import com.shabeebsara.plinth.tools.SelectTool;
import com.shabeebsara.plinth.tools.Tool;
import com.shabeebsara.plinth.ui.HudView;
import com.shabeebsara.plinth.ui.Icons;
import com.shabeebsara.plinth.ui.ModelView;
import com.shabeebsara.plinth.ui.Palette;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class MainActivity extends Activity implements Editor.Listener, ModelView.ContextMenuHost {
    private static final int RC_OPEN = 11, RC_SAVE_AS = 12, RC_EXPORT = 13;
    private static final int C_BG = 0xff121219, C_PANEL = 0xff1c1b26, C_PANEL2 = 0xff262435, C_TEXT = 0xffe8e6f0,
            C_MUTED = 0xff9d99b0, C_ACCENT = 0xff8b5cf6;

    private final Editor ed = new Editor();
    private ModelView view;
    private HudView hud;
    private TextView hintView, vcbLabel, titleView;
    private EditText vcb;
    private final Map<String, Tool> tools = new LinkedHashMap<>();
    private final Map<String, ImageButton> toolButtons = new LinkedHashMap<>();
    private ImageButton multiBtn, copyBtn;
    private FrameLayout stage;
    private Uri currentUri;
    private String pendingExport;
    private SharedPreferences prefs;
    private float dens;

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setStatusBarColor(C_BG);
        getWindow().setNavigationBarColor(C_BG);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        dens = getResources().getDisplayMetrics().density;
        ed.density = dens;
        ed.listener = this;
        prefs = getSharedPreferences("plinth", MODE_PRIVATE);

        tools.put("select", new SelectTool(ed));
        tools.put("line", new DrawTools.LineTool(ed));
        tools.put("rect", new DrawTools.RectTool(ed));
        tools.put("circle", new DrawTools.CircleTool(ed));
        tools.put("arc", new DrawTools.ArcTool(ed));
        tools.put("pushpull", new ModifyTools.PushPullTool(ed));
        tools.put("offset", new ModifyTools.OffsetTool(ed));
        tools.put("move", new ModifyTools.MoveTool(ed));
        tools.put("rotate", new ModifyTools.RotateTool(ed));
        tools.put("scale", new ModifyTools.ScaleTool(ed));
        tools.put("tape", new OtherTools.TapeTool(ed));
        tools.put("dimension", new OtherTools.DimensionTool(ed));
        tools.put("paint", new OtherTools.PaintTool(ed));
        tools.put("eraser", new OtherTools.EraserTool(ed));
        tools.put("orbit", new OtherTools.OrbitTool(ed));
        tools.put("pan", new OtherTools.PanTool(ed));

        buildUi();
        restoreAutosave();
        setTool("select");
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent i) {
        if (i == null) return;
        Uri u = i.getData();
        if (u == null && Intent.ACTION_SEND.equals(i.getAction())) u = i.getParcelableExtra(Intent.EXTRA_STREAM);
        if (u != null && (Intent.ACTION_VIEW.equals(i.getAction()) || Intent.ACTION_SEND.equals(i.getAction()))) openOrImport(u);
    }

    @Override
    protected void onPause() {
        super.onPause();
        view.onPause();
        autosave();
    }

    @Override
    protected void onResume() {
        super.onResume();
        view.onResume();
    }

    private File autosaveFile() { return new File(getFilesDir(), "autosave.plinth"); }

    private void autosave() {
        try {
            byte[] data;
            synchronized (ed) {
                data = SceneIO.snapshot(ed.scene);
            }
            File tmp = new File(getFilesDir(), "autosave.tmp");
            OutputStream os = new FileOutputStream(tmp);
            java.util.zip.GZIPOutputStream gz = new java.util.zip.GZIPOutputStream(os);
            gz.write(data);
            gz.close();
            //noinspection ResultOfMethodCallIgnored
            tmp.renameTo(autosaveFile());
            prefs.edit().putString("name", ed.fileName).putString("uri", currentUri == null ? null : currentUri.toString())
                    .putBoolean("dirty", ed.dirty).apply();
        } catch (Exception ignored) {
        }
    }

    private void restoreAutosave() {
        File f = autosaveFile();
        if (!f.exists()) {
            synchronized (ed) {
                ed.camera.zoomExtents(null);
            }
            return;
        }
        try {
            InputStream is = new java.util.zip.GZIPInputStream(new FileInputStream(f));
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int r;
            while ((r = is.read(buf)) > 0) bo.write(buf, 0, r);
            is.close();
            Scene s = SceneIO.restore(bo.toByteArray());
            synchronized (ed) {
                ed.replaceScene(s, true);
                ed.fileName = prefs.getString("name", "Untitled");
                ed.dirty = prefs.getBoolean("dirty", false);
                String u = prefs.getString("uri", null);
                currentUri = u == null ? null : Uri.parse(u);
                ed.camera.zoomExtents(ed.scene.bounds());
            }
        } catch (Exception e) {
            toast("Could not restore the last session");
        }
        updateTitle();
    }

    // ------------------------------------------------------------------ UI construction

    private int dp(float v) { return Math.round(v * dens); }

    private GradientDrawable roundBg(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private TextView menuButton(String text, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(C_TEXT);
        t.setTextSize(14);
        t.setPadding(dp(12), dp(8), dp(12), dp(8));
        t.setBackground(roundBg(0x00000000, 8));
        t.setOnClickListener(l);
        t.setClickable(true);
        t.setFocusable(false);
        return t;
    }

    private ImageButton iconButton(String icon, String desc, View.OnClickListener l, int sizeDp) {
        ImageButton b = new ImageButton(this);
        b.setImageDrawable(new Icons(icon));
        b.setContentDescription(desc);
        b.setBackground(roundBg(0x00000000, 10));
        b.setPadding(dp(9), dp(9), dp(9), dp(9));
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        b.setOnClickListener(l);
        b.setFocusable(false);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        if (android.os.Build.VERSION.SDK_INT >= 26) b.setTooltipText(desc);
        return b;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(C_BG);

        // ---- top bar
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(8), dp(4), dp(8), dp(4));
        top.setBackgroundColor(C_PANEL);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_logo);
        top.addView(logo, new LinearLayout.LayoutParams(dp(30), dp(30)));
        titleView = new TextView(this);
        titleView.setTextColor(C_TEXT);
        titleView.setTextSize(15);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setPadding(dp(8), 0, dp(8), 0);
        titleView.setSingleLine(true);
        titleView.setMaxWidth(dp(170));
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        top.addView(titleView);
        HorizontalScrollView menus = new HorizontalScrollView(this);
        menus.setHorizontalScrollBarEnabled(false);
        LinearLayout ml = new LinearLayout(this);
        ml.setOrientation(LinearLayout.HORIZONTAL);
        ml.addView(menuButton("File", new View.OnClickListener() { @Override public void onClick(View v) { fileMenu(v); } }));
        ml.addView(menuButton("Edit", new View.OnClickListener() { @Override public void onClick(View v) { editMenu(v); } }));
        ml.addView(menuButton("View", new View.OnClickListener() { @Override public void onClick(View v) { viewMenu(v); } }));
        ml.addView(menuButton("Tags", new View.OnClickListener() { @Override public void onClick(View v) { tagsDialog(); } }));
        ml.addView(menuButton("Materials", new View.OnClickListener() { @Override public void onClick(View v) { materialsDialog(); } }));
        ml.addView(menuButton("Help", new View.OnClickListener() { @Override public void onClick(View v) { helpDialog(); } }));
        menus.addView(ml);
        top.addView(menus, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        top.addView(iconButton("undo", "Undo (Ctrl+Z)", new View.OnClickListener() {
            @Override public void onClick(View v) { synchronized (ed) { ed.undo(); } }
        }, 40));
        top.addView(iconButton("redo", "Redo (Ctrl+Y)", new View.OnClickListener() {
            @Override public void onClick(View v) { synchronized (ed) { ed.redo(); } }
        }, 40));
        root.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));

        // ---- stage
        stage = new FrameLayout(this);
        hud = new HudView(this, ed);
        view = new ModelView(this, ed, hud);
        view.setContextMenuHost(this);
        stage.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        stage.addView(hud, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // left toolbar
        ScrollView tbScroll = new ScrollView(this);
        tbScroll.setVerticalScrollBarEnabled(false);
        LinearLayout tb = new LinearLayout(this);
        tb.setOrientation(LinearLayout.VERTICAL);
        tb.setPadding(dp(4), dp(4), dp(4), dp(4));
        tb.setBackground(roundBg(0xee1c1b26, 14));
        String[][] order = {
                {"select", "Select (Space)"}, {"line", "Line (L)"}, {"rect", "Rectangle (R)"}, {"circle", "Circle (C)"},
                {"arc", "Arc (A)"}, {"pushpull", "Push/Pull (P)"}, {"offset", "Offset (F)"}, {"move", "Move (M)"},
                {"rotate", "Rotate (Q)"}, {"scale", "Scale (S)"}, {"tape", "Tape Measure (T)"}, {"dimension", "Dimension (D)"},
                {"paint", "Paint (B)"}, {"eraser", "Eraser (E)"}};
        for (final String[] t : order) {
            ImageButton btn = iconButton(t[0], t[1], new View.OnClickListener() {
                @Override public void onClick(View v) { setTool(t[0]); }
            }, 44);
            toolButtons.put(t[0], btn);
            tb.addView(btn);
        }
        tbScroll.addView(tb);
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.CENTER_VERTICAL);
        tlp.leftMargin = dp(8);
        tlp.topMargin = dp(8);
        tlp.bottomMargin = dp(8);
        stage.addView(tbScroll, tlp);

        // right floating nav
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.VERTICAL);
        nav.setPadding(dp(4), dp(4), dp(4), dp(4));
        nav.setBackground(roundBg(0xee1c1b26, 14));
        ImageButton orbit = iconButton("orbit", "Orbit (O)", new View.OnClickListener() {
            @Override public void onClick(View v) { setTool("orbit"); }
        }, 44);
        toolButtons.put("orbit", orbit);
        nav.addView(orbit);
        ImageButton pan = iconButton("pan", "Pan (H)", new View.OnClickListener() {
            @Override public void onClick(View v) { setTool("pan"); }
        }, 44);
        toolButtons.put("pan", pan);
        nav.addView(pan);
        nav.addView(iconButton("extents", "Zoom Extents (Shift+Z)", new View.OnClickListener() {
            @Override public void onClick(View v) { zoomExtents(); }
        }, 44));
        multiBtn = iconButton("multi", "Multi-select (tap adds to selection)", new View.OnClickListener() {
            @Override public void onClick(View v) {
                SelectTool st = (SelectTool) tools.get("select");
                st.multi = !st.multi;
                multiBtn.setBackground(roundBg(st.multi ? C_ACCENT : 0, 10));
                toast(st.multi ? "Multi-select on: taps add/remove" : "Multi-select off");
            }
        }, 44);
        nav.addView(multiBtn);
        copyBtn = iconButton("copy", "Copy mode for Move/Rotate (Ctrl)", new View.OnClickListener() {
            @Override public void onClick(View v) {
                ed.copyMode = !ed.copyMode;
                copyBtn.setBackground(roundBg(ed.copyMode ? C_ACCENT : 0, 10));
                toast(ed.copyMode ? "Copy mode on: Move/Rotate make copies" : "Copy mode off");
            }
        }, 44);
        nav.addView(copyBtn);
        for (final String ax : new String[]{"X", "Y", "Z"}) {
            TextView t = new TextView(this);
            t.setText(ax);
            t.setGravity(Gravity.CENTER);
            t.setTextSize(15);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setTextColor(ax.equals("X") ? 0xffef6b6f : ax.equals("Y") ? 0xff4cc38a : 0xff7b93f0);
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    synchronized (ed) {
                        if (ed.tool != null) ed.tool.key(ax.equals("X") ? "Right" : ax.equals("Y") ? "Left" : "Up");
                        ed.changed();
                    }
                }
            });
            t.setContentDescription("Lock " + ax + " axis");
            nav.addView(t, new LinearLayout.LayoutParams(dp(44), dp(36)));
        }
        FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.END | Gravity.CENTER_VERTICAL);
        nlp.rightMargin = dp(8);
        stage.addView(nav, nlp);

        root.addView(stage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        // ---- bottom bar
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        bottom.setPadding(dp(10), dp(4), dp(8), dp(4));
        bottom.setBackgroundColor(C_PANEL);
        hintView = new TextView(this);
        hintView.setTextColor(C_MUTED);
        hintView.setTextSize(12);
        hintView.setMaxLines(2);
        bottom.addView(hintView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        vcbLabel = new TextView(this);
        vcbLabel.setTextColor(C_MUTED);
        vcbLabel.setTextSize(12);
        vcbLabel.setPadding(dp(8), 0, dp(6), 0);
        bottom.addView(vcbLabel);
        vcb = new EditText(this);
        vcb.setTextColor(C_TEXT);
        vcb.setHintTextColor(0xff5f5b73);
        vcb.setTextSize(14);
        vcb.setSingleLine(true);
        vcb.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        vcb.setImeOptions(EditorInfo.IME_ACTION_DONE);
        vcb.setBackground(roundBg(C_PANEL2, 8));
        vcb.setPadding(dp(10), dp(6), dp(10), dp(6));
        vcb.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                submitVcb();
                return true;
            }
        });
        bottom.addView(vcb, new LinearLayout.LayoutParams(dp(150), dp(36)));
        root.addView(bottom, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        updateTitle();
    }

    private void updateTitle() {
        titleView.setText((ed.dirty ? "• " : "") + ed.fileName);
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private AlertDialog.Builder dialog() { return new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert); }

    // ------------------------------------------------------------------ editor callbacks

    @Override
    public void onModelChanged() {
        if (view != null) view.refresh();
        runOnUiThread(new Runnable() {
            @Override public void run() { updateTitle(); }
        });
    }

    @Override
    public void onStatus(final String hint, final String label, final String value) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                hintView.setText(hint);
                vcbLabel.setText(label);
                if (!vcb.hasFocus()) {
                    vcb.setHint(value == null ? "" : value);
                }
            }
        });
    }

    private void setTool(String id) {
        Tool t = tools.get(id);
        if (t == null) return;
        synchronized (ed) {
            ed.setTool(t);
        }
        for (Map.Entry<String, ImageButton> en : toolButtons.entrySet()) {
            boolean on = en.getKey().equals(id);
            en.getValue().setBackground(roundBg(on ? C_ACCENT : 0, 10));
        }
        hintView.setText(t.hint());
        vcbLabel.setText(t.vcbLabel());
        vcb.setText("");
        vcb.setHint("");
    }

    private void submitVcb() {
        String s = vcb.getText().toString().trim();
        if (s.isEmpty()) return;
        boolean ok;
        synchronized (ed) {
            ok = ed.tool != null && ed.tool.value(s);
        }
        if (!ok) toast("Can't use \"" + s + "\" here");
        vcb.setText("");
        vcb.clearFocus();
        hideKeyboard();
        view.refresh();
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(vcb.getWindowToken(), 0);
    }

    private void zoomExtents() {
        synchronized (ed) {
            ed.camera.zoomExtents(ed.scene.bounds());
            ed.changed();
        }
    }

    // ------------------------------------------------------------------ keyboard

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        // a mouse right-click can arrive as BACK on some devices
        if (code == KeyEvent.KEYCODE_BACK && e.getSource() != 0 && (e.getSource() & android.view.InputDevice.SOURCE_MOUSE) == android.view.InputDevice.SOURCE_MOUSE)
            return true;
        if (e.getAction() != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(e);
        ed.modifierCtrl = e.isCtrlPressed();
        ed.modifierShift = e.isShiftPressed();
        if (vcb.hasFocus()) {
            if (code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                submitVcb();
                return true;
            }
            if (code == KeyEvent.KEYCODE_ESCAPE) {
                vcb.setText("");
                vcb.clearFocus();
                hideKeyboard();
                return true;
            }
            return super.dispatchKeyEvent(e);
        }
        if (handleShortcut(e)) {
            view.refresh();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    private boolean handleShortcut(KeyEvent e) {
        int code = e.getKeyCode();
        boolean ctrl = e.isCtrlPressed() || e.isMetaPressed(), shift = e.isShiftPressed();
        if (ctrl) {
            switch (code) {
                case KeyEvent.KEYCODE_Z:
                    synchronized (ed) { if (shift) ed.redo(); else ed.undo(); }
                    return true;
                case KeyEvent.KEYCODE_Y:
                    synchronized (ed) { ed.redo(); }
                    return true;
                case KeyEvent.KEYCODE_S:
                    if (shift) saveAs(); else save();
                    return true;
                case KeyEvent.KEYCODE_O:
                    openPicker();
                    return true;
                case KeyEvent.KEYCODE_N:
                    newModel();
                    return true;
                case KeyEvent.KEYCODE_A:
                    synchronized (ed) { ed.selectAll(); }
                    return true;
                case KeyEvent.KEYCODE_1: setView("top"); return true;
                case KeyEvent.KEYCODE_2: setView("front"); return true;
                case KeyEvent.KEYCODE_3: setView("right"); return true;
                case KeyEvent.KEYCODE_4: setView("back"); return true;
                case KeyEvent.KEYCODE_5: setView("left"); return true;
                case KeyEvent.KEYCODE_0: setView("iso"); return true;
                default:
                    return false;
            }
        }
        switch (code) {
            case KeyEvent.KEYCODE_ESCAPE:
                synchronized (ed) {
                    if (ed.tool != null && !ed.tool.key("Escape")) ed.exitContext();
                    ed.axisLock = null;
                    ed.changed();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_UP: return toolKey("Up");
            case KeyEvent.KEYCODE_DPAD_DOWN: return toolKey("Down");
            case KeyEvent.KEYCODE_DPAD_LEFT: return toolKey("Left");
            case KeyEvent.KEYCODE_DPAD_RIGHT: return toolKey("Right");
            case KeyEvent.KEYCODE_DEL:
            case KeyEvent.KEYCODE_FORWARD_DEL:
                deleteSelection();
                return true;
            case KeyEvent.KEYCODE_SPACE: setTool("select"); return true;
            case KeyEvent.KEYCODE_L: setTool("line"); return true;
            case KeyEvent.KEYCODE_R: setTool("rect"); return true;
            case KeyEvent.KEYCODE_C: setTool("circle"); return true;
            case KeyEvent.KEYCODE_A: setTool("arc"); return true;
            case KeyEvent.KEYCODE_P: setTool("pushpull"); return true;
            case KeyEvent.KEYCODE_F: setTool("offset"); return true;
            case KeyEvent.KEYCODE_M: setTool("move"); return true;
            case KeyEvent.KEYCODE_Q: setTool("rotate"); return true;
            case KeyEvent.KEYCODE_S: setTool("scale"); return true;
            case KeyEvent.KEYCODE_T: setTool("tape"); return true;
            case KeyEvent.KEYCODE_D: setTool("dimension"); return true;
            case KeyEvent.KEYCODE_B: setTool("paint"); return true;
            case KeyEvent.KEYCODE_E: setTool("eraser"); return true;
            case KeyEvent.KEYCODE_O: setTool("orbit"); return true;
            case KeyEvent.KEYCODE_H: setTool("pan"); return true;
            case KeyEvent.KEYCODE_Z:
                if (shift) { zoomExtents(); return true; }
                return false;
            case KeyEvent.KEYCODE_G:
                makeGroup(shift);
                return true;
            case KeyEvent.KEYCODE_ENTER:
                return false;
            default:
                break;
        }
        // start typing into the measurement box
        int ch = e.getUnicodeChar();
        if (ch > 0) {
            char c = (char) ch;
            if (Character.isDigit(c) || c == '.' || c == ',' || c == '-' || c == '\'' || c == '"' || c == '*' || c == '/' || c == 'x' || c == '[') {
                vcb.requestFocus();
                vcb.setText(String.valueOf(c));
                vcb.setSelection(vcb.getText().length());
                return true;
            }
        }
        return false;
    }

    private boolean toolKey(String k) {
        synchronized (ed) {
            if (ed.tool != null) ed.tool.key(k);
            ed.changed();
        }
        return true;
    }

    @Override
    public void onBackPressed() {
        synchronized (ed) {
            if (ed.tool != null && ed.tool.busy()) {
                ed.tool.reset();
                ed.changed();
                return;
            }
            if (!ed.contextPath.isEmpty()) {
                ed.exitContext();
                return;
            }
            if (!(ed.tool instanceof SelectTool)) {
                setTool("select");
                return;
            }
        }
        autosave();
        super.onBackPressed();
    }

    // ------------------------------------------------------------------ menus

    private void setView(String v) {
        synchronized (ed) {
            ed.camera.setView(v);
            ed.changed();
        }
    }

    private void fileMenu(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        Menu m = pm.getMenu();
        m.add(0, 1, 0, "New");
        m.add(0, 2, 0, "Open… (.plinth) / Import…");
        m.add(0, 3, 0, "Save");
        m.add(0, 4, 0, "Save As…");
        m.add(0, 10, 0, "Export COLLADA .dae (for SketchUp)");
        m.add(0, 11, 0, "Export OBJ (.zip)");
        m.add(0, 12, 0, "Export STL");
        m.add(0, 13, 0, "Export DXF (AutoCAD, mm)");
        m.add(0, 20, 0, "Units…");
        m.add(0, 21, 0, "Model Info");
        pm.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override public boolean onMenuItemClick(MenuItem it) {
                switch (it.getItemId()) {
                    case 1: newModel(); break;
                    case 2: openPicker(); break;
                    case 3: save(); break;
                    case 4: saveAs(); break;
                    case 10: export("dae"); break;
                    case 11: export("zip"); break;
                    case 12: export("stl"); break;
                    case 13: export("dxf"); break;
                    case 20: unitsDialog(); break;
                    case 21: infoDialog(); break;
                    default: break;
                }
                return true;
            }
        });
        pm.show();
    }

    private void editMenu(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        fillEditMenu(pm.getMenu(), true);
        pm.setOnMenuItemClickListener(editHandler());
        pm.show();
    }

    private void fillEditMenu(Menu m, boolean full) {
        if (full) {
            m.add(0, 1, 0, "Undo");
            m.add(0, 2, 0, "Redo");
            m.add(0, 3, 0, "Select All");
            m.add(0, 4, 0, "Select None");
        }
        m.add(0, 5, 0, "Delete");
        m.add(0, 6, 0, "Make Group (G)");
        m.add(0, 7, 0, "Make Component (Shift+G)");
        m.add(0, 8, 0, "Explode");
        m.add(0, 9, 0, "Edit Group / Component");
        m.add(0, 10, 0, "Close Group");
        m.add(0, 11, 0, "Reverse Faces");
        m.add(0, 12, 0, "Make Faces from Edges (plans)");
        m.add(0, 13, 0, "Merge Coplanar Faces");
        m.add(0, 14, 0, "Rename…");
        m.add(0, 15, 0, "Move to Tag…");
        m.add(0, 16, 0, "Make Unique");
        if (!full) m.add(0, 17, 0, "Zoom Extents");
    }

    private PopupMenu.OnMenuItemClickListener editHandler() {
        return new PopupMenu.OnMenuItemClickListener() {
            @Override public boolean onMenuItemClick(MenuItem it) {
                editAction(it.getItemId());
                view.refresh();
                return true;
            }
        };
    }

    private void editAction(int id) {
        synchronized (ed) {
            switch (id) {
                case 1: ed.undo(); break;
                case 2: ed.redo(); break;
                case 3: ed.selectAll(); break;
                case 4: ed.selection.clear(); ed.changed(); break;
                case 5: deleteSelection(); break;
                case 6: makeGroup(false); break;
                case 7: makeGroup(true); break;
                case 8: explode(); break;
                case 9:
                    for (Object o : ed.selection) if (o instanceof Instance) { ed.enterContext((Instance) o); break; }
                    break;
                case 10: ed.exitContext(); break;
                case 11: {
                    ed.beginOp();
                    for (Object o : ed.selection) if (o instanceof Face) ed.ctxDef().mesh.reverseFace((Face) o);
                    ed.changed();
                    break;
                }
                case 12: {
                    ed.beginOp();
                    int n = 0;
                    List<Object> sel = new ArrayList<>(ed.selection);
                    boolean any = false;
                    for (Object o : sel) if (o instanceof Instance) {
                        any = true;
                        n += makeFacesDeep(((Instance) o).def, 0);
                    }
                    if (!any) n = FaceBuilder.makeAllFaces(ed.ctxDef().mesh, new ArrayList<>(ed.ctxDef().mesh.edges));
                    ed.changed();
                    toast(n + " faces created");
                    break;
                }
                case 13: {
                    ed.beginOp();
                    Cleanup.mergeCoplanar(ed.ctxDef().mesh);
                    ed.changed();
                    break;
                }
                case 14: renameDialog(); break;
                case 15: moveToTagDialog(); break;
                case 16: {
                    ed.beginOp();
                    for (Object o : ed.selection) if (o instanceof Instance) {
                        Instance i = (Instance) o;
                        i.def = Ops.copyDef(ed.scene, i.def);
                    }
                    ed.changed();
                    break;
                }
                case 17: zoomExtents(); break;
                default: break;
            }
        }
    }

    private int makeFacesDeep(ComponentDef d, int depth) {
        if (depth > 8) return 0;
        int n = FaceBuilder.makeAllFaces(d.mesh, new ArrayList<>(d.mesh.edges));
        for (Instance i : d.children) n += makeFacesDeep(i.def, depth + 1);
        return n;
    }

    @Override
    public void showContextMenu(float x, float y) {
        View anchor = new View(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(1, 1);
        lp.leftMargin = (int) x;
        lp.topMargin = (int) y;
        stage.addView(anchor, lp);
        final View a = anchor;
        PopupMenu pm = new PopupMenu(this, anchor);
        fillEditMenu(pm.getMenu(), false);
        pm.setOnMenuItemClickListener(editHandler());
        pm.setOnDismissListener(new PopupMenu.OnDismissListener() {
            @Override public void onDismiss(PopupMenu menu) { stage.removeView(a); }
        });
        pm.show();
    }

    private void viewMenu(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        Menu m = pm.getMenu();
        m.add(0, 1, 0, "Zoom Extents");
        m.add(0, 2, 0, "Iso");
        m.add(0, 3, 0, "Top");
        m.add(0, 4, 0, "Front");
        m.add(0, 5, 0, "Back");
        m.add(0, 6, 0, "Left");
        m.add(0, 7, 0, "Right");
        m.add(0, 8, 0, ed.camera.ortho ? "Perspective" : "Parallel Projection");
        m.add(0, 9, 0, ed.xray ? "X-Ray Off" : "X-Ray");
        m.add(0, 10, 0, ed.showGrid ? "Hide Grid & Axes" : "Show Grid & Axes");
        pm.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override public boolean onMenuItemClick(MenuItem it) {
                synchronized (ed) {
                    switch (it.getItemId()) {
                        case 1: zoomExtents(); break;
                        case 2: setView("iso"); break;
                        case 3: setView("top"); break;
                        case 4: setView("front"); break;
                        case 5: setView("back"); break;
                        case 6: setView("left"); break;
                        case 7: setView("right"); break;
                        case 8: ed.camera.ortho = !ed.camera.ortho; break;
                        case 9: ed.xray = !ed.xray; break;
                        case 10: ed.showGrid = !ed.showGrid; break;
                        default: break;
                    }
                    ed.changed();
                }
                return true;
            }
        });
        pm.show();
    }

    // ------------------------------------------------------------------ edit actions

    private void deleteSelection() {
        synchronized (ed) {
            if (ed.selection.isEmpty()) return;
            ed.beginOp();
            Ops.deleteSelection(ed.scene, ed.ctxDef(), new ArrayList<>(ed.selection));
            ed.selection.clear();
            ed.changed();
        }
    }

    private void makeGroup(boolean component) {
        synchronized (ed) {
            if (ed.selection.isEmpty()) {
                toast("Select something first");
                return;
            }
            ed.beginOp();
            Instance i = Ops.makeGroup(ed.scene, ed.ctxDef(), new ArrayList<>(ed.selection), component, null);
            ed.selection.clear();
            ed.selection.add(i);
            ed.changed();
        }
        toast(component ? "Component created" : "Group created");
    }

    private void explode() {
        synchronized (ed) {
            List<Instance> l = new ArrayList<>();
            for (Object o : ed.selection) if (o instanceof Instance) l.add((Instance) o);
            if (l.isEmpty()) return;
            ed.beginOp();
            for (Instance i : l) Ops.explode(ed.scene, ed.ctxDef(), i);
            ed.selection.clear();
            ed.changed();
        }
    }

    private void renameDialog() {
        Instance target = null;
        for (Object o : ed.selection) if (o instanceof Instance) target = (Instance) o;
        if (target == null) {
            toast("Select a group or component");
            return;
        }
        final Instance t = target;
        final EditText in = new EditText(this);
        in.setText(t.def.isGroup ? (t.name == null || t.name.isEmpty() ? t.def.name : t.name) : t.def.name);
        dialog().setTitle("Rename").setView(in).setPositiveButton("OK", (d, w) -> {
            synchronized (ed) {
                ed.beginOp();
                String n = in.getText().toString().trim();
                if (!n.isEmpty()) {
                    t.name = n;
                    t.def.name = ed.scene.uniqueDefName(n).equals(n) || t.def.name.equals(n) ? n : ed.scene.uniqueDefName(n);
                }
                ed.changed();
            }
        }).setNegativeButton("Cancel", null).show();
    }

    private void moveToTagDialog() {
        final List<Instance> insts = new ArrayList<>();
        for (Object o : ed.selection) if (o instanceof Instance) insts.add((Instance) o);
        if (insts.isEmpty()) {
            toast("Tags apply to groups/components. Select one first.");
            return;
        }
        final List<Tag> tags = new ArrayList<>(ed.scene.tags);
        String[] names = new String[tags.size()];
        for (int i = 0; i < names.length; i++) names[i] = tags.get(i).name;
        dialog().setTitle("Move to tag").setItems(names, (d, which) -> {
            synchronized (ed) {
                ed.beginOp();
                for (Instance i : insts) i.tag = tags.get(which);
                ed.changed();
            }
        }).show();
    }

    // ------------------------------------------------------------------ tags & materials

    private void tagsDialog() {
        final LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(10), dp(20), 0);
        ScrollView sv = new ScrollView(this);
        sv.addView(l);
        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            l.removeAllViews();
            for (final Tag t : ed.scene.tags) {
                CheckBox cb = new CheckBox(this);
                cb.setText(t.name);
                cb.setTextColor(C_TEXT);
                cb.setChecked(t.visible);
                cb.setOnCheckedChangeListener((b, on) -> {
                    synchronized (ed) {
                        t.visible = on;
                        ed.picker.invalidate();
                        ed.changed();
                    }
                });
                l.addView(cb);
            }
            final EditText in = new EditText(this);
            in.setHint("New tag name");
            in.setTextColor(C_TEXT);
            l.addView(in);
            TextView add = menuButton("+ Add tag", v -> {
                String n = in.getText().toString().trim();
                if (n.isEmpty()) return;
                synchronized (ed) {
                    ed.scene.tag(n);
                    ed.dirty = true;
                }
                rebuild[0].run();
            });
            add.setTextColor(C_ACCENT);
            l.addView(add);
        };
        rebuild[0].run();
        dialog().setTitle("Tags (visibility)").setView(sv).setPositiveButton("Done", null).show();
    }

    private void materialsDialog() {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setPadding(dp(16), dp(8), dp(16), 0);
        GridLayout g = new GridLayout(this);
        g.setColumnCount(6);
        final AlertDialog[] dlg = new AlertDialog[1];
        List<Object[]> items = new ArrayList<>();
        items.add(new Object[]{"Default", 0xffedebe6, 1f});
        for (Material m : ed.scene.materials) items.add(new Object[]{m.name, m.color, m.opacity});
        for (Object[] sw : Palette.SWATCHES) {
            boolean exists = false;
            for (Material m : ed.scene.materials) if (m.name.equals(sw[0])) exists = true;
            if (!exists) items.add(sw);
        }
        for (final Object[] it : items) {
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            View sw = new View(this);
            GradientDrawable gd = roundBg((Integer) it[1], 8);
            gd.setAlpha(Math.round(255 * Math.max(0.35f, (Float) it[2])));
            String cur = ed.currentMaterial == null ? "Default" : ed.currentMaterial.name;
            if (cur.equals(it[0])) gd.setStroke(dp(3), C_ACCENT);
            sw.setBackground(gd);
            cell.addView(sw, new LinearLayout.LayoutParams(dp(40), dp(40)));
            TextView tv = new TextView(this);
            tv.setText((String) it[0]);
            tv.setTextSize(9);
            tv.setTextColor(C_MUTED);
            tv.setGravity(Gravity.CENTER);
            tv.setMaxLines(2);
            cell.addView(tv, new LinearLayout.LayoutParams(dp(52), ViewGroup.LayoutParams.WRAP_CONTENT));
            cell.setPadding(dp(2), dp(4), dp(2), dp(4));
            cell.setOnClickListener(v -> {
                pickMaterial((String) it[0], (Integer) it[1], (Float) it[2]);
                if (dlg[0] != null) dlg[0].dismiss();
            });
            g.addView(cell);
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(g);
        outer.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(330)));
        TextView custom = menuButton("+ Custom color…", v -> {
            if (dlg[0] != null) dlg[0].dismiss();
            customColorDialog();
        });
        custom.setTextColor(C_ACCENT);
        outer.addView(custom);
        dlg[0] = dialog().setTitle("Materials").setView(outer).setNegativeButton("Close", null).show();
    }

    private void pickMaterial(String name, int color, float opacity) {
        synchronized (ed) {
            if (name.equals("Default")) ed.currentMaterial = null;
            else {
                Material m = ed.scene.material(name, color);
                m.opacity = opacity;
                ed.currentMaterial = m;
            }
        }
        setTool("paint");
    }

    private void customColorDialog() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(10), dp(20), 0);
        final View preview = new View(this);
        l.addView(preview, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)));
        final EditText name = new EditText(this);
        name.setHint("Material name");
        name.setTextColor(C_TEXT);
        l.addView(name);
        final int[] rgba = {180, 140, 110, 100};
        final String[] labels = {"Red", "Green", "Blue", "Opacity %"};
        final Runnable upd = () -> preview.setBackground(roundBg(Color.argb(255 * rgba[3] / 100, rgba[0], rgba[1], rgba[2]), 8));
        for (int i = 0; i < 4; i++) {
            final int k = i;
            TextView t = new TextView(this);
            t.setText(labels[i]);
            t.setTextColor(C_MUTED);
            l.addView(t);
            SeekBar sb = new SeekBar(this);
            sb.setMax(i == 3 ? 100 : 255);
            sb.setProgress(rgba[i]);
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int p, boolean f) { rgba[k] = k == 3 ? Math.max(5, p) : p; upd.run(); }
                @Override public void onStartTrackingTouch(SeekBar s) {}
                @Override public void onStopTrackingTouch(SeekBar s) {}
            });
            l.addView(sb);
        }
        upd.run();
        dialog().setTitle("Custom material").setView(l).setPositiveButton("Use", (d, w) -> {
            String n = name.getText().toString().trim();
            if (n.isEmpty()) n = String.format(Locale.US, "Color %02X%02X%02X", rgba[0], rgba[1], rgba[2]);
            synchronized (ed) {
                Material existing = null;
                for (Material m : ed.scene.materials) if (m.name.equals(n)) existing = m;
                if (existing != null) {
                    ed.beginOp();
                    existing.color = Color.rgb(rgba[0], rgba[1], rgba[2]);
                    existing.opacity = rgba[3] / 100f;
                    ed.scene.matVersion++;
                    ed.changed();
                }
            }
            pickMaterial(n, Color.rgb(rgba[0], rgba[1], rgba[2]), rgba[3] / 100f);
        }).setNegativeButton("Cancel", null).show();
    }

    // ------------------------------------------------------------------ dialogs

    private void unitsDialog() {
        final Units[] us = Units.values();
        String[] names = {"Millimeters (mm)", "Centimeters (cm)", "Meters (m)", "Feet & inches", "Inches"};
        int cur = ed.scene.units.ordinal();
        dialog().setTitle("Units").setSingleChoiceItems(names, cur, (d, which) -> {
            synchronized (ed) {
                ed.scene.units = us[which];
                ed.dirty = true;
                ed.changed();
            }
            d.dismiss();
        }).show();
    }

    private void infoDialog() {
        String s;
        synchronized (ed) {
            double[] b = ed.scene.bounds();
            s = "Faces: " + ed.scene.countFaces() + "\nDefinitions: " + ed.scene.defs.size() + "\nMaterials: " + ed.scene.materials.size()
                    + "\nTags: " + ed.scene.tags.size() + "\nUnits: " + ed.scene.units.label
                    + (b == null ? "" : "\nSize: " + ed.fmt(b[3] - b[0]) + " × " + ed.fmt(b[4] - b[1]) + " × " + ed.fmt(b[5] - b[2]));
        }
        dialog().setTitle("Model info").setMessage(s).setPositiveButton("OK", null).show();
    }

    private void helpDialog() {
        String s = "PLINTH by Shabeeb Sara\n\n"
                + "TOUCH\n• 1 finger: use the tool (Select: drag to orbit)\n• 2 fingers: pan + pinch zoom\n• 3 fingers: orbit\n"
                + "• Long-press: object menu\n• X/Y/Z buttons: lock drawing axis\n• Type exact values in the box at the bottom right\n\n"
                + "MOUSE & KEYBOARD\n• Middle-drag: orbit, Shift+middle: pan, wheel: zoom\n• Right-click: object menu\n"
                + "• Space Select, L Line, R Rectangle, C Circle, A Arc, P Push/Pull, F Offset, M Move, Q Rotate, S Scale,"
                + " T Tape, D Dimension, B Paint, E Eraser, O Orbit, H Pan, Shift+Z Zoom extents\n"
                + "• G Group, Shift+G Component, Del Delete, Esc Cancel/close group\n"
                + "• Arrows lock axis: → X, ← Y, ↑ Z, ↓ unlock\n• Ctrl+Z / Ctrl+Y undo/redo, Ctrl+S save, Ctrl+O open\n"
                + "• Ctrl+1 Top, Ctrl+2 Front, Ctrl+3 Right, Ctrl+0 Iso\n• Just start typing numbers to enter a length (e.g. 3000, 3m, 10'6\", 4000,3000)\n"
                + "• Move: after a copy type x5 (5 copies) or /5 (divide)\n\n"
                + "SKETCHUP COMPATIBILITY\n• To SketchUp: File > Export COLLADA .dae, then in SketchUp: File > Import > COLLADA (.dae).\n"
                + "• From SketchUp (furniture, decor, models): in SketchUp use File > Export > 3D Model > COLLADA (.dae), then Import here.\n"
                + "• .skp files cannot be opened directly (closed format). OBJ, STL and DXF also work.\n\n"
                + "AUTOCAD PLANS\n• Save as DXF (ASCII) in AutoCAD, then Import. Each layer becomes a tag. Closed outlines become faces you can Push/Pull "
                + "(double-tap the plan to edit inside it). DWG must be saved as DXF first.";
        dialog().setTitle("Help").setMessage(s).setPositiveButton("OK", null).show();
    }

    // ------------------------------------------------------------------ files

    private void newModel() {
        Runnable go = () -> {
            synchronized (ed) {
                ed.replaceScene(new Scene(), true);
                ed.fileName = "Untitled";
                currentUri = null;
                ed.camera.setView("iso");
                ed.camera.zoomExtents(null);
                ed.changed();
            }
            updateTitle();
        };
        if (ed.dirty) {
            dialog().setTitle("New model").setMessage("Discard unsaved changes?").setPositiveButton("Discard", (d, w) -> go.run())
                    .setNegativeButton("Cancel", null).show();
        } else go.run();
    }

    private void openPicker() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, RC_OPEN);
        } catch (Exception e) {
            toast("No file picker available");
        }
    }

    private void save() {
        if (currentUri == null) {
            saveAs();
            return;
        }
        writeTo(currentUri, "plinth");
    }

    private void saveAs() {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/octet-stream");
        String base = ed.fileName.replaceAll("\\.[A-Za-z0-9]+$", "");
        i.putExtra(Intent.EXTRA_TITLE, base + ".plinth");
        startActivityForResult(i, RC_SAVE_AS);
    }

    private void export(String fmt) {
        pendingExport = fmt;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(fmt.equals("zip") ? "application/zip" : "application/octet-stream");
        String base = ed.fileName.replaceAll("\\.[A-Za-z0-9]+$", "");
        i.putExtra(Intent.EXTRA_TITLE, base + "." + fmt);
        startActivityForResult(i, RC_EXPORT);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        if (req == RC_OPEN) {
            try {
                getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {}
            openOrImport(u);
        } else if (req == RC_SAVE_AS) {
            try {
                getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (Exception ignored) {}
            currentUri = u;
            ed.fileName = displayName(u);
            writeTo(u, "plinth");
        } else if (req == RC_EXPORT && pendingExport != null) {
            writeTo(u, pendingExport);
        }
    }

    private String displayName(Uri u) {
        String name = null;
        try (Cursor c = getContentResolver().query(u, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (i >= 0) name = c.getString(i);
            }
        } catch (Exception ignored) {}
        if (name == null) name = u.getLastPathSegment();
        return name == null ? "Model" : name;
    }

    private interface Job {
        String run() throws Exception;
    }

    /** Run file work off the UI thread with a small progress dialog. */
    private void background(String title, final Job job) {
        LinearLayout l = new LinearLayout(this);
        l.setPadding(dp(24), dp(20), dp(24), dp(20));
        l.setGravity(Gravity.CENTER_VERTICAL);
        ProgressBar pb = new ProgressBar(this);
        l.addView(pb);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(C_TEXT);
        t.setPadding(dp(16), 0, 0, 0);
        l.addView(t);
        final AlertDialog d = dialog().setView(l).setCancelable(false).show();
        new Thread(() -> {
            String msg;
            try {
                msg = job.run();
            } catch (OutOfMemoryError e) {
                msg = "Not enough memory for this file on this device.";
            } catch (Exception e) {
                msg = "Failed: " + e.getMessage();
            }
            final String m = msg;
            runOnUiThread(() -> {
                d.dismiss();
                updateTitle();
                view.refresh();
                if (m != null) toast(m);
            });
        }, "plinth-io").start();
    }

    private void writeTo(final Uri u, final String fmt) {
        background("Saving…", () -> {
            byte[] snap;
            synchronized (ed) {
                snap = SceneIO.snapshot(ed.scene);
            }
            // work on a copy so the UI stays responsive
            Scene s = SceneIO.restore(snap);
            OutputStream os = getContentResolver().openOutputStream(u, "wt");
            if (os == null) throw new java.io.IOException("Cannot write file");
            try {
                switch (fmt) {
                    case "plinth": SceneIO.save(s, os); break;
                    case "dae": DaeExporter.export(s, os); break;
                    case "zip": MeshFormats.exportObjZip(s, os, ed.fileName.replaceAll("\\.[A-Za-z0-9]+$", "")); break;
                    case "stl": MeshFormats.exportStl(s, os); break;
                    case "dxf": DxfIO.export(s, os); break;
                    default: break;
                }
            } finally {
                os.close();
            }
            if (fmt.equals("plinth")) {
                synchronized (ed) {
                    ed.dirty = false;
                }
                return "Saved " + ed.fileName;
            }
            return "Exported " + displayName(u);
        });
    }

    private void openOrImport(final Uri u) {
        final String name = displayName(u);
        String lower = name.toLowerCase(Locale.US);
        final String base = name.replaceAll("\\.[A-Za-z0-9]+$", "");
        if (lower.endsWith(".skp")) {
            dialog().setTitle("SketchUp .skp file").setMessage(
                    "Plinth can't read .skp files directly (it's a closed SketchUp format).\n\n"
                            + "In SketchUp: File > Export > 3D Model > COLLADA (.dae), then import the .dae here. "
                            + "Components, groups and colors come through.").setPositiveButton("OK", null).show();
            return;
        }
        if (lower.endsWith(".dwg")) {
            dialog().setTitle("DWG file").setMessage("DWG is not supported. In AutoCAD use Save As > DXF (ASCII), then import the .dxf here.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        if (lower.endsWith(".plinth")) {
            background("Opening…", () -> {
                InputStream is = getContentResolver().openInputStream(u);
                Scene s = SceneIO.load(is);
                is.close();
                synchronized (ed) {
                    ed.replaceScene(s, true);
                    ed.fileName = name;
                    currentUri = u;
                    ed.camera.zoomExtents(ed.scene.bounds());
                    ed.changed();
                }
                return null;
            });
            return;
        }
        if (lower.endsWith(".dae") || lower.endsWith(".zae") || lower.endsWith(".kmz")) {
            if (!lower.endsWith(".dae")) {
                toast("Please export a plain .dae file (not .kmz/.zae)");
                return;
            }
            background("Importing COLLADA…", () -> {
                InputStream is = getContentResolver().openInputStream(u);
                synchronized (ed) {
                    ed.beginOp();
                    try {
                        Instance i = DaeImporter.importInto(ed.scene, ed.ctxDef(), is, base);
                        afterImport(i);
                    } catch (Exception e) {
                        ed.cancelOp();
                        throw e;
                    } finally {
                        is.close();
                    }
                }
                return "Imported " + name;
            });
            return;
        }
        if (lower.endsWith(".obj") || lower.endsWith(".stl")) {
            unitPrompt(lower.endsWith(".stl") ? 0.001 : 1.0, true, false, (scale, yUp, faces) -> background("Importing…", () -> {
                InputStream is = getContentResolver().openInputStream(u);
                synchronized (ed) {
                    ed.beginOp();
                    try {
                        Instance i = lower.endsWith(".obj") ? MeshFormats.importObj(ed.scene, ed.ctxDef(), is, base, scale)
                                : MeshFormats.importStl(ed.scene, ed.ctxDef(), is, base, scale);
                        if (yUp) i.transform = Mat4.rotation(Vec3.X, Math.PI / 2).mul(i.transform);
                        afterImport(i);
                    } catch (Exception e) {
                        ed.cancelOp();
                        throw e;
                    } finally {
                        is.close();
                    }
                }
                return "Imported " + name;
            }));
            return;
        }
        if (lower.endsWith(".dxf")) {
            background("Reading DXF…", () -> {
                InputStream is = getContentResolver().openInputStream(u);
                final List<String[]> pairs = DxfIO.readPairs(is);
                is.close();
                final double detected = DxfIO.detectUnits(pairs);
                runOnUiThread(() -> unitPrompt(Double.isNaN(detected) ? 0.001 : detected, false, true, (scale, yUp, faces) ->
                        background("Importing plan…", () -> {
                            DxfIO.Options o = new DxfIO.Options();
                            o.unitScale = scale;
                            o.makeFaces = faces;
                            synchronized (ed) {
                                ed.beginOp();
                                try {
                                    Instance i = DxfIO.importDxf(ed.scene, ed.ctxDef(), pairs, base, o);
                                    afterImport(i);
                                } catch (Exception e) {
                                    ed.cancelOp();
                                    throw e;
                                }
                            }
                            return "Imported " + name + (Double.isNaN(detected) ? "" : " (units from file)");
                        })));
                return null;
            });
            return;
        }
        toast("Unsupported file: " + name + " (use .plinth, .dae, .obj, .stl or .dxf)");
    }

    private void afterImport(Instance i) {
        ed.selection.clear();
        ed.selection.add(i);
        ed.picker.invalidate();
        ed.camera.zoomExtents(ed.scene.bounds());
        ed.changed();
    }

    private interface UnitChoice {
        void chosen(double scale, boolean yUp, boolean makeFaces);
    }

    private void unitPrompt(double defScale, boolean showYUp, boolean showFaces, final UnitChoice cb) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(10), dp(20), 0);
        TextView t = new TextView(this);
        t.setText("File units");
        t.setTextColor(C_MUTED);
        l.addView(t);
        final RadioGroup rg = new RadioGroup(this);
        final double[] scales = {0.001, 0.01, 1.0, 0.0254, 0.3048};
        String[] names = {"Millimeters", "Centimeters", "Meters", "Inches", "Feet"};
        int sel = 0;
        for (int i = 0; i < scales.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setText(names[i]);
            rb.setTextColor(C_TEXT);
            rb.setId(100 + i);
            rg.addView(rb);
            if (Math.abs(scales[i] - defScale) < 1e-9) sel = i;
        }
        rg.check(100 + sel);
        l.addView(rg);
        final CheckBox yUp = new CheckBox(this);
        yUp.setText("Model is Y-up (rotate to Z-up)");
        yUp.setTextColor(C_TEXT);
        if (showYUp) l.addView(yUp);
        final CheckBox faces = new CheckBox(this);
        faces.setText("Create faces from closed outlines (for Push/Pull)");
        faces.setTextColor(C_TEXT);
        faces.setChecked(true);
        if (showFaces) l.addView(faces);
        dialog().setTitle("Import options").setView(l).setPositiveButton("Import", (d, w) -> {
            int idx = rg.getCheckedRadioButtonId() - 100;
            cb.chosen(scales[Math.max(0, Math.min(scales.length - 1, idx))], yUp.isChecked(), faces.isChecked());
        }).setNegativeButton("Cancel", null).show();
    }
}
