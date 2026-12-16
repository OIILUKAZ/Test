package app.k00byme.chessassistant.extension;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.text.Normalizer;
import java.util.Locale;

/**
 * Board-only appearance preferences for the Stockfish/Coach visual layer.
 * It does not modify the Chess game, move input, capture, or Stream services.
 */
final class BoardAppearanceSettings {
    static final int STYLE_ROUNDED = 0;
    static final int STYLE_SQUARE = 1;
    static final int STYLE_SHARP = 2;

    private static final String PREFS = "chess_assistant_board_appearance";
    private static final int[] PALETTE = {
            0xFF2F73D8, 0xFF16A085, 0xFF25A9E0, 0xFFE0A526,
            0xFFE05A67, 0xFF8A58C7, 0xFF36A657, 0xFFE6E6E6,
            0xFF30343B, 0xFF111111
    };
    private static volatile Settings cached;

    interface BooleanAction { void run(boolean value); }
    interface ColorAction { void run(int value); }

    static final class Settings {
        boolean showArrows = true;
        boolean showDestination = true;
        boolean showFeedbackIcons = true;
        int playerArrowColor = 0xFF2F73D8;
        int opponentArrowColor = 0xFFE05A67;
        int destinationColor = 0xFF36A657;
        int widthPercent = 28;
        int opacityPercent = 84;
        int arrowStyle = STYLE_ROUNDED;

        Settings copy() {
            Settings copy = new Settings();
            copy.showArrows = showArrows;
            copy.showDestination = showDestination;
            copy.showFeedbackIcons = showFeedbackIcons;
            copy.playerArrowColor = playerArrowColor;
            copy.opponentArrowColor = opponentArrowColor;
            copy.destinationColor = destinationColor;
            copy.widthPercent = widthPercent;
            copy.opacityPercent = opacityPercent;
            copy.arrowStyle = arrowStyle;
            return copy;
        }
    }

    private BoardAppearanceSettings() {}

    static Settings load(Context context) {
        Settings current = cached;
        if (current != null) return current.copy();
        synchronized (BoardAppearanceSettings.class) {
            if (cached == null) {
                SharedPreferences p = context.getApplicationContext()
                        .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                Settings s = new Settings();
                s.showArrows = p.getBoolean("show_arrows", true);
                s.showDestination = p.getBoolean("show_destination", true);
                s.showFeedbackIcons = p.getBoolean("show_feedback_icons", true);
                s.playerArrowColor = p.getInt("player_color", s.playerArrowColor);
                s.opponentArrowColor = p.getInt("opponent_color", s.opponentArrowColor);
                s.destinationColor = p.getInt("destination_color", s.destinationColor);
                s.widthPercent = clamp(p.getInt("width_percent", 28), 10, 46);
                s.opacityPercent = clamp(p.getInt("opacity_percent", 84), 10, 100);
                s.arrowStyle = clamp(p.getInt("arrow_style", STYLE_ROUNDED),
                        STYLE_ROUNDED, STYLE_SHARP);
                cached = s;
            }
            return cached.copy();
        }
    }

    private static void save(Context context, Settings s) {
        context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean("show_arrows", s.showArrows)
                .putBoolean("show_destination", s.showDestination)
                .putBoolean("show_feedback_icons", s.showFeedbackIcons)
                .putInt("player_color", s.playerArrowColor)
                .putInt("opponent_color", s.opponentArrowColor)
                .putInt("destination_color", s.destinationColor)
                .putInt("width_percent", s.widthPercent)
                .putInt("opacity_percent", s.opacityPercent)
                .putInt("arrow_style", s.arrowStyle)
                .apply();
        cached = s.copy();
    }

    /**
     * Adds the assistant's appearance row immediately after Chess.com's "Piece sounds"
     * row when that customization menu is present. A positioned overlay row is used
     * only when the host menu is not backed by a vertical LinearLayout.
     */
    private static final String THEME_MENU_TAG = "chess_assistant_theme_menu_entry";
    private static final Handler THEME_MENU_HANDLER = new Handler(Looper.getMainLooper());

    static void installMenu(Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        View content = activity.findViewById(android.R.id.content);
        if (!(content instanceof ViewGroup)) return;
        ViewGroup root = (ViewGroup) content;
        if (root.findViewWithTag(THEME_MENU_TAG) != null) return;

        FrameLayout overlay = new FrameLayout(activity);
        overlay.setTag(THEME_MENU_TAG);
        overlay.setClickable(false);
        overlay.setFocusable(false);
        root.addView(overlay, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final View[] entry = new View[1];
        Runnable sync = new Runnable() {
            @Override public void run() {
                if (activity.isFinishing()
                        || (android.os.Build.VERSION.SDK_INT >= 17 && activity.isDestroyed())) {
                    THEME_MENU_HANDLER.removeCallbacks(this);
                    detach(overlay);
                    return;
                }
                entry[0] = syncMenuEntry(activity, overlay, entry[0],
                        () -> show(activity, null));
                THEME_MENU_HANDLER.postDelayed(this, 350L);
            }
        };
        THEME_MENU_HANDLER.postDelayed(sync, 300L);
    }

    static View syncMenuEntry(Activity activity, FrameLayout overlay, View existing,
                              Runnable onClick) {
        if (activity == null || overlay == null || activity.isFinishing()) return existing;
        View decor;
        try {
            Window window = activity.getWindow();
            decor = window == null ? null : window.getDecorView();
        } catch (Throwable ignored) {
            decor = null;
        }
        View anchor = decor == null ? null : findPieceSoundsAnchor(decor, overlay);
        if (anchor == null || !anchor.isShown() || anchor.getWidth() <= 0) {
            Rect semanticBounds = decor == null ? null : findPieceSoundsAccessibilityBounds(decor);
            if (semanticBounds == null || semanticBounds.isEmpty()) {
                if (existing != null) existing.setVisibility(View.GONE);
                return existing;
            }
            if (existing == null || existing.getParent() != overlay) {
                detach(existing);
                existing = createMenuEntry(activity, decor, onClick);
                overlay.addView(existing);
            }
            int[] overlayLocation = new int[2];
            overlay.getLocationOnScreen(overlayLocation);
            int width = Math.max(dp(activity, 180), semanticBounds.width());
            int height = Math.max(dp(activity, 44), semanticBounds.height());
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(width, height);
            params.leftMargin = Math.max(0, semanticBounds.left - overlayLocation[0]);
            params.topMargin = Math.max(0, semanticBounds.bottom - overlayLocation[1]);
            existing.setLayoutParams(params);
            existing.setVisibility(View.VISIBLE);
            existing.bringToFront();
            return existing;
        }

        LinearLayout verticalParent = findVerticalParent(anchor);
        if (verticalParent != null) {
            if (existing == null || existing.getParent() != verticalParent) {
                detach(existing);
                TextView entry = createMenuEntry(activity, anchor, onClick);
                View row = directChildOf(verticalParent, anchor);
                int index = row == null ? verticalParent.getChildCount() - 1
                        : verticalParent.indexOfChild(row);
                LinearLayout.LayoutParams lp = matchingParams(row);
                verticalParent.addView(entry, Math.max(0, index + 1), lp);
                existing = entry;
            } else {
                existing.setVisibility(View.VISIBLE);
                existing.setOnClickListener(v -> onClick.run());
            }
            return existing;
        }

        // Fallback for non-LinearLayout menu containers: place a row directly below
        // the native sound option without intercepting any other menu controls.
        if (existing == null || existing.getParent() != overlay) {
            detach(existing);
            existing = createMenuEntry(activity, anchor, onClick);
            overlay.addView(existing);
        }
        int[] a = new int[2];
        int[] o = new int[2];
        anchor.getLocationOnScreen(a);
        overlay.getLocationOnScreen(o);
        int width = Math.max(dp(activity, 180), anchor.getWidth());
        int height = Math.max(dp(activity, 44), anchor.getHeight());
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(width, height);
        lp.leftMargin = Math.max(0, a[0] - o[0]);
        lp.topMargin = Math.max(0, a[1] - o[1] + anchor.getHeight());
        existing.setLayoutParams(lp);
        existing.setVisibility(View.VISIBLE);
        existing.bringToFront();
        return existing;
    }

    private static TextView createMenuEntry(Context context, View anchor, Runnable onClick) {
        TextView entry = new TextView(context);
        entry.setText("Aparência do assistente");
        entry.setGravity(Gravity.CENTER_VERTICAL);
        entry.setPadding(dp(context, 16), dp(context, 11), dp(context, 16), dp(context, 11));
        entry.setTextSize(14);
        entry.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        entry.setTextColor(anchor instanceof TextView
                ? ((TextView) anchor).getCurrentTextColor() : 0xFFFFFFFF);
        entry.setMinHeight(dp(context, 44));
        entry.setClickable(true);
        entry.setFocusable(true);
        try {
            android.util.TypedValue value = new android.util.TypedValue();
            if (context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground,
                    value, true) && value.resourceId != 0) {
                entry.setBackgroundResource(value.resourceId);
            }
        } catch (Throwable ignored) {}
        entry.setOnClickListener(v -> onClick.run());
        return entry;
    }

    private static LinearLayout.LayoutParams matchingParams(View row) {
        int height = ViewGroup.LayoutParams.WRAP_CONTENT;
        int left = 0, top = 0, right = 0, bottom = 0;
        if (row != null && row.getLayoutParams() != null) {
            ViewGroup.LayoutParams old = row.getLayoutParams();
            if (old.height > 0) height = old.height;
            if (old instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) old;
                left = margins.leftMargin;
                top = margins.topMargin;
                right = margins.rightMargin;
                bottom = margins.bottomMargin;
            }
        }
        LinearLayout.LayoutParams result =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height);
        result.setMargins(left, top, right, bottom);
        return result;
    }

    private static LinearLayout findVerticalParent(View anchor) {
        View child = anchor;
        ViewParentLoop:
        while (child.getParent() instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) child.getParent();
            if (parent instanceof LinearLayout
                    && ((LinearLayout) parent).getOrientation() == LinearLayout.VERTICAL) {
                return (LinearLayout) parent;
            }
            child = parent;
            if (child.getParent() == null) break ViewParentLoop;
        }
        return null;
    }

    private static View directChildOf(ViewGroup parent, View descendant) {
        View child = descendant;
        while (child != null && child.getParent() != parent) {
            if (!(child.getParent() instanceof View)) return null;
            child = (View) child.getParent();
        }
        return child;
    }

    private static void detach(View view) {
        if (view != null && view.getParent() instanceof ViewGroup) {
            ((ViewGroup) view.getParent()).removeView(view);
        }
    }

    private static Rect findPieceSoundsAccessibilityBounds(View decor) {
        AccessibilityNodeInfo root = null;
        try {
            root = decor.createAccessibilityNodeInfo();
            return findPieceSoundsAccessibilityNode(root);
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (root != null) root.recycle();
        }
    }

    private static Rect findPieceSoundsAccessibilityNode(AccessibilityNodeInfo node) {
        if (node == null) return null;
        try {
            StringBuilder text = new StringBuilder();
            CharSequence label = node.getText();
            CharSequence description = node.getContentDescription();
            if (label != null) text.append(label).append(' ');
            if (description != null) text.append(description).append(' ');
            if (android.os.Build.VERSION.SDK_INT >= 18) {
                String viewId = node.getViewIdResourceName();
                if (viewId != null) text.append(viewId);
            }
            if (matchesPieceSoundsText(text.toString())) {
                Rect bounds = new Rect();
                node.getBoundsInScreen(bounds);
                if (!bounds.isEmpty()) return bounds;
            }
            for (int i = 0; i < node.getChildCount(); i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child == null) continue;
                try {
                    Rect found = findPieceSoundsAccessibilityNode(child);
                    if (found != null) return found;
                } finally {
                    child.recycle();
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static boolean matchesPieceSoundsText(String source) {
        String value = Normalizer.normalize(source, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").toLowerCase(Locale.US);
        boolean piece = value.contains("piece") || value.contains("peca")
                || value.contains("pieza") || value.contains("peces");
        boolean sound = value.contains("sound") || value.contains("som")
                || value.contains("sons") || value.contains("sonid")
                || value.contains("audio");
        return (piece && sound) || value.contains("piece_sounds")
                || value.contains("piece-sounds") || value.contains("piecesounds")
                || value.contains("sons_das_pecas") || value.contains("sons-das-pecas")
                || value.contains("pecas_som") || value.contains("pecas-som");
    }

    private static View findPieceSoundsAnchor(View view, View skip) {
        if (view == null || view == skip || view.getVisibility() != View.VISIBLE) return null;
        if (matchesPieceSounds(view)) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findPieceSoundsAnchor(group.getChildAt(i), skip);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static boolean matchesPieceSounds(View view) {
        StringBuilder text = new StringBuilder();
        if (view instanceof TextView) {
            CharSequence value = ((TextView) view).getText();
            if (value != null) text.append(value).append(' ');
        }
        try {
            CharSequence description = view.getContentDescription();
            if (description != null) text.append(description).append(' ');
            if (view.getId() != View.NO_ID) {
                text.append(view.getResources().getResourceEntryName(view.getId()));
            }
        } catch (Throwable ignored) {}
        return matchesPieceSoundsText(text.toString());
    }

    static void show(Activity activity, Runnable onChanged) {
        if (activity == null || activity.isFinishing()) return;
        final Settings settings = load(activity);
        final Dialog dialog = new Dialog(activity);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(activity, 16), dp(activity, 14), dp(activity, 16), dp(activity, 14));
        root.setBackgroundColor(0xFF181B20);

        TextView title = new TextView(activity);
        title.setText("Aparência das setas e feedback");
        title.setTextColor(Color.WHITE);
        title.setTextSize(18);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView subtitle = new TextView(activity);
        subtitle.setText("Prévia ao vivo — as alterações são salvas automaticamente.");
        subtitle.setTextColor(0xFFB8C0CC);
        subtitle.setTextSize(12);
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subtitleParams.topMargin = dp(activity, 4);
        root.addView(subtitle, subtitleParams);

        BoardPreview preview = new BoardPreview(activity, settings);
        LinearLayout.LayoutParams previewParams = new LinearLayout.LayoutParams(
                dp(activity, 216), dp(activity, 216));
        previewParams.gravity = Gravity.CENTER_HORIZONTAL;
        previewParams.topMargin = dp(activity, 12);
        previewParams.bottomMargin = dp(activity, 10);
        root.addView(preview, previewParams);

        ScrollView scroll = new ScrollView(activity);
        LinearLayout controls = new LinearLayout(activity);
        controls.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(controls);

        addSwitch(controls, activity, "Mostrar seta de sugestão", settings.showArrows,
                value -> { settings.showArrows = value; changed(activity, settings, preview, onChanged); });
        addSwitch(controls, activity, "Destacar casa de destino", settings.showDestination,
                value -> { settings.showDestination = value; changed(activity, settings, preview, onChanged); });
        addSwitch(controls, activity, "Mostrar ícones de feedback", settings.showFeedbackIcons,
                value -> { settings.showFeedbackIcons = value; changed(activity, settings, preview, onChanged); });

        addColorSection(controls, activity, "Cor da seta do jogador", settings.playerArrowColor,
                color -> { settings.playerArrowColor = color; changed(activity, settings, preview, onChanged); });
        addColorSection(controls, activity, "Cor da seta do adversário", settings.opponentArrowColor,
                color -> { settings.opponentArrowColor = color; changed(activity, settings, preview, onChanged); });
        addColorSection(controls, activity, "Cor da casa destacada", settings.destinationColor,
                color -> { settings.destinationColor = color; changed(activity, settings, preview, onChanged); });

        addSeekBar(controls, activity, "Espessura da seta", 10, 46, settings.widthPercent,
                value -> { settings.widthPercent = value; changed(activity, settings, preview, onChanged); }, "%");
        addSeekBar(controls, activity, "Opacidade da seta", 10, 100, settings.opacityPercent,
                value -> { settings.opacityPercent = value; changed(activity, settings, preview, onChanged); }, "%");

        TextView shapeLabel = sectionLabel(activity, "Formato da seta");
        controls.addView(shapeLabel);
        RadioGroup styles = new RadioGroup(activity);
        styles.setOrientation(RadioGroup.VERTICAL);
        String[] names = {"Arredondada", "Quadrada", "Ponta mais fina"};
        for (int i = 0; i < names.length; i++) {
            RadioButton option = new RadioButton(activity);
            option.setText(names[i]);
            option.setTextColor(Color.WHITE);
            option.setId(100 + i);
            styles.addView(option);
        }
        styles.check(100 + settings.arrowStyle);
        styles.setOnCheckedChangeListener((group, checkedId) -> {
            if (checkedId >= 100 && checkedId <= 102) {
                settings.arrowStyle = checkedId - 100;
                changed(activity, settings, preview, onChanged);
            }
        });
        controls.addView(styles);

        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        Button reset = new Button(activity);
        reset.setText("Restaurar padrão");
        reset.setOnClickListener(v -> {
            Settings defaults = new Settings();
            copyInto(defaults, settings);
            save(activity, settings);
            preview.setSettings(settings);
            preview.invalidate();
            if (onChanged != null) onChanged.run();
            dialog.dismiss();
            show(activity, onChanged);
        });
        LinearLayout.LayoutParams resetParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        resetParams.topMargin = dp(activity, 8);
        root.addView(reset, resetParams);

        dialog.setContentView(root);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setLayout((int) (activity.getResources().getDisplayMetrics().widthPixels * 0.94f),
                    (int) (activity.getResources().getDisplayMetrics().heightPixels * 0.88f));
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
    }

    private static void copyInto(Settings from, Settings to) {
        to.showArrows = from.showArrows;
        to.showDestination = from.showDestination;
        to.showFeedbackIcons = from.showFeedbackIcons;
        to.playerArrowColor = from.playerArrowColor;
        to.opponentArrowColor = from.opponentArrowColor;
        to.destinationColor = from.destinationColor;
        to.widthPercent = from.widthPercent;
        to.opacityPercent = from.opacityPercent;
        to.arrowStyle = from.arrowStyle;
    }

    private static void changed(Context context, Settings settings, BoardPreview preview,
                                Runnable onChanged) {
        save(context, settings);
        preview.setSettings(settings);
        preview.invalidate();
        if (onChanged != null) onChanged.run();
    }

    private static void addSwitch(LinearLayout parent, Context context, String label,
                                  boolean checked, BooleanAction action) {
        Switch control = new Switch(context);
        control.setText(label);
        control.setTextColor(Color.WHITE);
        control.setTextSize(14);
        control.setChecked(checked);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(context, 4);
        parent.addView(control, lp);
        control.setOnCheckedChangeListener((button, value) -> action.run(value));
    }

    private static void addColorSection(LinearLayout parent, Activity activity, String label,
                                        int selected, ColorAction action) {
        TextView heading = sectionLabel(activity, label);
        LinearLayout.LayoutParams headingParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        headingParams.topMargin = dp(activity, 8);
        parent.addView(heading, headingParams);

        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int color : PALETTE) {
            TextView swatch = new TextView(activity);
            GradientDrawable shape = new GradientDrawable();
            shape.setColor(color);
            shape.setCornerRadius(dp(activity, 7));
            shape.setStroke(dp(activity, color == selected ? 3 : 1),
                    color == selected ? Color.WHITE : 0xFF737B86);
            swatch.setBackground(shape);
            swatch.setText(color == selected ? "✓" : "");
            swatch.setTextColor(color == 0xFFE6E6E6 ? Color.BLACK : Color.WHITE);
            swatch.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(activity, 30),
                    dp(activity, 30));
            lp.rightMargin = dp(activity, 6);
            row.addView(swatch, lp);
            swatch.setOnClickListener(v -> action.run(color));
        }
        Button custom = new Button(activity);
        custom.setText("HEX");
        custom.setTextSize(10);
        LinearLayout.LayoutParams customParams = new LinearLayout.LayoutParams(
                dp(activity, 52), dp(activity, 34));
        row.addView(custom, customParams);
        custom.setOnClickListener(v -> askCustomColor(activity, action));
        HorizontalScrollView swatchScroll = new HorizontalScrollView(activity);
        swatchScroll.setHorizontalScrollBarEnabled(false);
        swatchScroll.addView(row);
        parent.addView(swatchScroll);
    }

    private static void askCustomColor(Activity activity, ColorAction action) {
        EditText input = new EditText(activity);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setHint("#RRGGBB ou #AARRGGBB");
        new AlertDialog.Builder(activity)
                .setTitle("Cor personalizada")
                .setView(input)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Aplicar", (dialog, which) -> {
                    try {
                        String value = input.getText().toString().trim();
                        if (!value.startsWith("#")) value = "#" + value;
                        action.run(Color.parseColor(value));
                    } catch (Throwable ignored) {
                        new AlertDialog.Builder(activity)
                                .setMessage("Cor inválida. Use #RRGGBB ou #AARRGGBB.")
                                .setPositiveButton("OK", null).show();
                    }
                }).show();
    }

    private static void addSeekBar(LinearLayout parent, Activity activity, String label,
                                   int min, int max, int initial, IntAction action, String suffix) {
        LinearLayout block = new LinearLayout(activity);
        block.setOrientation(LinearLayout.VERTICAL);
        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = sectionLabel(activity, label);
        TextView value = sectionLabel(activity, initial + suffix);
        value.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        header.addView(name, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(value, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        block.addView(header);
        SeekBar seek = new SeekBar(activity);
        seek.setMax(max - min);
        seek.setProgress(initial - min);
        block.addView(seek);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int current = min + progress;
                value.setText(current + suffix);
                if (fromUser) action.run(current);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(activity, 8);
        parent.addView(block, lp);
    }

    interface IntAction { void run(int value); }

    private static TextView sectionLabel(Context context, String value) {
        TextView label = new TextView(context);
        label.setText(value);
        label.setTextColor(0xFFE4E8EE);
        label.setTextSize(13);
        return label;
    }

    static void drawArrow(Canvas canvas, Paint paint, float startX, float startY,
                          float endX, float endY, float square, int color, Settings settings) {
        float dx = endX - startX;
        float dy = endY - startY;
        float length = (float) Math.hypot(dx, dy);
        if (length < 1.0f) return;
        float ux = dx / length;
        float uy = dy / length;
        float nx = -uy;
        float ny = ux;
        // Use a scale-independent visual minimum; Android canvas coordinates are pixels.
        float shaftWidth = Math.max(2.0f, square * settings.widthPercent / 100.0f);
        float headWidth = square * (settings.arrowStyle == STYLE_SHARP ? 0.82f : 0.68f);
        float headLength = Math.min(square * (settings.arrowStyle == STYLE_SHARP ? 0.90f : 0.72f),
                length * 0.42f);
        float baseX = endX - ux * headLength;
        float baseY = endY - uy * headLength;
        float alpha = 255.0f * settings.opacityPercent / 100.0f;

        paint.setColor(color);
        paint.setAlpha((int) alpha);
        if (settings.arrowStyle == STYLE_ROUNDED) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(shaftWidth);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            canvas.drawLine(startX, startY, baseX, baseY, paint);
            paint.setStyle(Paint.Style.FILL);
            Path head = new Path();
            head.moveTo(endX, endY);
            head.lineTo(baseX + nx * headWidth * 0.5f, baseY + ny * headWidth * 0.5f);
            head.lineTo(baseX - nx * headWidth * 0.5f, baseY - ny * headWidth * 0.5f);
            head.close();
            canvas.drawPath(head, paint);
        } else {
            float shaftHalf = shaftWidth * 0.5f;
            float headHalf = headWidth * 0.5f;
            Path arrow = new Path();
            arrow.moveTo(startX + nx * shaftHalf, startY + ny * shaftHalf);
            arrow.lineTo(baseX + nx * shaftHalf, baseY + ny * shaftHalf);
            arrow.lineTo(baseX + nx * headHalf, baseY + ny * headHalf);
            arrow.lineTo(endX, endY);
            arrow.lineTo(baseX - nx * headHalf, baseY - ny * headHalf);
            arrow.lineTo(baseX - nx * shaftHalf, baseY - ny * shaftHalf);
            arrow.lineTo(startX - nx * shaftHalf, startY - ny * shaftHalf);
            arrow.close();
            canvas.drawPath(arrow, paint);
        }
        paint.setAlpha(255);
        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStrokeJoin(Paint.Join.MITER);
    }

    private static final class BoardPreview extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private Settings settings;
        private Drawable badge;

        BoardPreview(Context context, Settings settings) {
            super(context);
            this.settings = settings.copy();
            try { badge = CoachIcons.load(context, "best"); } catch (Throwable ignored) {}
            setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        }

        void setSettings(Settings value) {
            settings = value.copy();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float size = Math.min(getWidth(), getHeight());
            float left = (getWidth() - size) / 2.0f;
            float top = (getHeight() - size) / 2.0f;
            float square = size / 8.0f;
            for (int row = 0; row < 8; row++) {
                for (int col = 0; col < 8; col++) {
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(((row + col) & 1) == 0 ? 0xFFF0D9B5 : 0xFFB58863);
                    canvas.drawRect(left + col * square, top + row * square,
                            left + (col + 1) * square, top + (row + 1) * square, paint);
                }
            }
            // Example e2-e4 move used only for the preview.
            float startX = left + 4.5f * square;
            float startY = top + 6.5f * square;
            float endX = left + 4.5f * square;
            float endY = top + 4.5f * square;
            if (settings.showDestination) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(settings.destinationColor);
                paint.setAlpha(105);
                canvas.drawRect(left + 4 * square, top + 4 * square,
                        left + 5 * square, top + 5 * square, paint);
                paint.setAlpha(255);
            }
            if (settings.showArrows) {
                drawArrow(canvas, paint, startX, startY, endX, endY, square,
                        settings.playerArrowColor, settings);
                // Separate opponent example so both color controls are previewed.
                drawArrow(canvas, paint,
                        left + 7.5f * square, top + 1.5f * square,
                        left + 7.5f * square, top + 3.5f * square,
                        square, settings.opponentArrowColor, settings);
            }
            if (settings.showFeedbackIcons && badge != null) {
                float badgeSize = square * 0.34f;
                float badgeLeft = left + 5 * square - badgeSize * 0.98f;
                float badgeTop = top + 4 * square + square * 0.02f;
                badge.setBounds(Math.round(badgeLeft), Math.round(badgeTop),
                        Math.round(badgeLeft + badgeSize), Math.round(badgeTop + badgeSize));
                badge.draw(canvas);
            }
        }
    }

    private static int dp(Context context, int value) {
        if (context == null) return value;
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}