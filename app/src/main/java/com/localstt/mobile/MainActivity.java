package com.localstt.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputType;
import android.text.Layout;
import android.text.Spannable;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.Base64;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.OverScroller;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Locale;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public class MainActivity extends Activity {
    private static final int REQUEST_OPEN = 1001;
    private static final int REQUEST_SAVE_AS = 1002;
    private static final String PREFS = "notepad_minus_phone";
    private static final String KEY_DRAFT = "draft";
    private static final String KEY_TITLE = "title";
    private static final String KEY_URI = "uri";
    private static final String KEY_DIRTY = "dirty";
    private static final String KEY_RECENT_URIS = "recent_uris";
    private static final String KEY_RECENT_TITLES = "recent_titles";
    private static final String KEY_OPEN_DOCUMENTS = "open_documents";
    private static final String KEY_ACTIVE_DOCUMENT_INDEX = "active_document_index";
    private static final int MAX_HISTORY = 80;
    private static final int MAX_RECENT_FILES = 6;
    private static final int MAX_TITLE_CHARS = 10;

    private SelectionEditText editor;
    private EditText findInput;
    private EditText replaceInput;
    private TextView titleView;
    private TextView statusView;
    private LineNumberView lineNumberView;
    private ScrollIndicatorView scrollIndicatorView;
    private HorizontalScrollView titleScroll;
    private LinearLayout titleStrip;
    private LinearLayout editorRow;
    private LinearLayout findPanel;
    private LinearLayout quickEditViewPanel;
    private Button quickEditViewButton;

    private SharedPreferences preferences;
    private Uri currentUri;
    private String currentTitle = "Untitled";
    private boolean dirty;
    private boolean internalChange;
    private boolean highlighting;
    private boolean findHighlighting;
    private boolean scrollTitlesToEnd;
    private boolean wordWrap = true;
    private boolean monospace = true;
    private int textSizeSp = 16;
    private String pendingSaveAsTitle = "note.txt";
    private final ArrayDeque<String> undoStack = new ArrayDeque<>();
    private final ArrayDeque<String> redoStack = new ArrayDeque<>();
    private final ArrayList<OpenDocument> openDocuments = new ArrayList<>();
    private int activeDocumentIndex = -1;

    private static final int COLOR_KEYWORD = 0xFF0B5CAD;
    private static final int COLOR_STRING = 0xFF0A7A31;
    private static final int COLOR_COMMENT = 0xFF8A8A8A;
    private static final int COLOR_NUMBER = 0xFF8A4FBF;
    private static final int COLOR_SECTION = 0xFFC65A00;
    private static final int HIGHLIGHT_LIMIT = 250;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        preferences = getSharedPreferences(PREFS, MODE_PRIVATE);
        getWindow().setStatusBarColor(Color.rgb(245, 246, 248));
        getWindow().setNavigationBarColor(Color.rgb(45, 108, 223));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().setDecorFitsSystemWindows(false);
        }
        buildUi();
        loadDraft();
        handleIncomingIntent(getIntent());
        updateStatus();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIncomingIntent(intent);
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveDraft();
    }

    @Override
    public void onBackPressed() {
        if (findPanel.getVisibility() == View.VISIBLE) {
            findPanel.setVisibility(View.GONE);
            return;
        }
        if (dirty) {
            confirmUnsavedChanges(
                    "Exit without saving?",
                    "Save changes to " + currentTitle + " before closing?",
                    () -> {
                        saveDocument();
                        if (!dirty) {
                            saveDraft();
                            MainActivity.super.onBackPressed();
                        }
                    },
                    () -> {
                        saveDraft();
                        MainActivity.super.onBackPressed();
                    });
            return;
        }
        saveDraft();
        super.onBackPressed();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(250, 250, 250));
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(
                    getLeftInset(insets),
                    getTopInset(insets),
                    getRightInset(insets),
                    getBottomInset(insets));
            return insets;
        });
        setContentView(root);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(12), dp(8), dp(12), dp(6));
        root.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        titleView = new TextView(this);
        titleView.setTextColor(Color.rgb(30, 30, 30));
        titleView.setTextSize(18);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setSingleLine(true);
        titleView.setVisibility(View.GONE);

        titleScroll = new HorizontalScrollView(this);
        titleScroll.setHorizontalScrollBarEnabled(false);
        titleScroll.setFillViewport(false);
        header.addView(titleScroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        titleStrip = new LinearLayout(this);
        titleStrip.setOrientation(LinearLayout.HORIZONTAL);
        titleStrip.setGravity(Gravity.CENTER_VERTICAL);
        titleScroll.addView(titleStrip, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView badge = new TextView(this);
        badge.setText("No ads");
        badge.setTextSize(12);
        badge.setTextColor(Color.rgb(45, 108, 223));
        badge.setPadding(dp(8), dp(4), dp(8), dp(4));
        header.addView(badge);

        HorizontalScrollView toolbarScroll = new HorizontalScrollView(this);
        toolbarScroll.setHorizontalScrollBarEnabled(false);
        toolbarScroll.setFillViewport(true);
        root.addView(toolbarScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setPadding(dp(8), dp(2), dp(8), dp(8));
        toolbarScroll.addView(toolbar, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        quickEditViewButton = addToolButton(toolbar, "▼", "Edit/View", v -> toggleQuickEditViewPanel());
        addToolButton(toolbar, "N", "New", v -> newDocument());
        addToolButton(toolbar, "O", "Open", v -> openDocumentPicker());
        addToolButton(toolbar, "S", "Save", v -> saveDocument());
        addToolButton(toolbar, "SA", "Save as", v -> saveAsDocument());
        addToolButton(toolbar, "F", "Find", v -> toggleFindPanel());
        TextView toolbarSpacer = new TextView(this);
        toolbar.addView(toolbarSpacer, new LinearLayout.LayoutParams(0, dp(38), 1));
        addToolButton(toolbar, "\u22EE", "Settings", this::showSettingsMenu);

        quickEditViewPanel = new LinearLayout(this);
        quickEditViewPanel.setOrientation(LinearLayout.HORIZONTAL);
        quickEditViewPanel.setPadding(dp(28), dp(2), dp(8), dp(6));
        quickEditViewPanel.setVisibility(View.GONE);
        root.addView(quickEditViewPanel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        addToolButton(quickEditViewPanel, "U", "Undo", v -> undo());
        addToolButton(quickEditViewPanel, "R", "Redo", v -> redo());
        addToolButton(quickEditViewPanel, "Wr", "Word wrap", v -> toggleWrap());
        addToolButton(quickEditViewPanel, "Mo", "Monospace", v -> toggleMonospace());
        addToolButton(quickEditViewPanel, "T-", "Text size -", v -> changeTextSize(-1));
        addToolButton(quickEditViewPanel, "T+", "Text size +", v -> changeTextSize(1));

        findPanel = new LinearLayout(this);
        findPanel.setOrientation(LinearLayout.VERTICAL);
        findPanel.setPadding(dp(10), dp(4), dp(10), dp(8));
        findPanel.setVisibility(View.GONE);
        root.addView(findPanel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout findRow = new LinearLayout(this);
        findRow.setOrientation(LinearLayout.HORIZONTAL);
        findPanel.addView(findRow);

        findInput = smallInput("Find");
        findRow.addView(findInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        findInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                updateFindHighlights(-1, -1);
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        addToolButton(findRow, "Prev", v -> findPrevious());
        addToolButton(findRow, "Next", v -> findNext());
        addToolButton(findRow, "Close", v -> {
            findPanel.setVisibility(View.GONE);
            clearFindHighlights();
        });

        LinearLayout replaceRow = new LinearLayout(this);
        replaceRow.setOrientation(LinearLayout.HORIZONTAL);
        findPanel.addView(replaceRow);

        replaceInput = smallInput("Replace");
        replaceRow.addView(replaceInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        addToolButton(replaceRow, "One", v -> replaceCurrent());
        addToolButton(replaceRow, "All", v -> replaceAll());

        editor = new SelectionEditText(this);
        editor.setBackgroundColor(Color.WHITE);
        editor.setTextColor(Color.rgb(24, 24, 24));
        editor.setTextSize(textSizeSp);
        editor.setTypeface(Typeface.MONOSPACE);
        editor.setGravity(Gravity.START | Gravity.TOP);
        editor.setMinLines(12);
        editor.setPadding(dp(8), dp(12), dp(12), dp(12));
        editor.setHorizontallyScrolling(false);
        editor.setVerticalScrollBarEnabled(false);
        editor.setScrollbarFadingEnabled(true);
        editor.setScrollBarStyle(View.SCROLLBARS_INSIDE_INSET);
        editor.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        editor.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);

        editorRow = new LinearLayout(this);
        editorRow.setOrientation(LinearLayout.HORIZONTAL);
        editorRow.setBackgroundColor(Color.WHITE);

        lineNumberView = new LineNumberView(this, editor);
        editorRow.addView(lineNumberView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout editorFrame = new FrameLayout(this);
        editorFrame.addView(editor, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        editorFrame.addView(new EditorTouchLayer(this, editor), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        editorRow.addView(editorFrame, new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.MATCH_PARENT,
                1));
        scrollIndicatorView = new ScrollIndicatorView(this, editor);
        editorRow.addView(scrollIndicatorView, new LinearLayout.LayoutParams(
                dp(3),
                ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(editorRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1));

        statusView = new TextView(this);
        statusView.setBackgroundColor(Color.rgb(235, 239, 247));
        statusView.setTextColor(Color.rgb(50, 55, 65));
        statusView.setTextSize(12);
        statusView.setPadding(dp(10), dp(6), dp(10), dp(8));
        root.addView(statusView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        editor.addTextChangedListener(new TextWatcher() {
            private String before;

            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                before = s.toString();
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int beforeCount, int count) {
                if (!internalChange && !highlighting && !findHighlighting && before != null) {
                    pushUndo(before);
                    redoStack.clear();
                    setDirty(true);
                }
                updateStatus();
                scheduleHighlighting();
                updateFindHighlights(editor.getSelectionStart(), editor.getSelectionEnd());
            }

            @Override
            public void afterTextChanged(Editable s) {
                saveDraft();
            }
        });

        editor.setSelectionListener((selStart, selEnd) -> updateStatus());
        editor.setScrollListener(() -> {
            if (lineNumberView != null) {
                lineNumberView.invalidate();
            }
            if (scrollIndicatorView != null) {
                scrollIndicatorView.invalidate();
            }
        });
        editor.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (lineNumberView != null) {
                lineNumberView.refresh();
            }
            if (scrollIndicatorView != null) {
                scrollIndicatorView.invalidate();
            }
        });
    }

    private Button addToolButton(LinearLayout parent, String label, View.OnClickListener listener) {
        return addToolButton(parent, label, label, listener);
    }

    private Button addToolButton(LinearLayout parent, String label, String description, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(12);
        button.setAllCaps(false);
        button.setContentDescription(description);
        button.setTooltipText(description);
        button.setMinHeight(dp(36));
        button.setMinWidth(dp(36));
        button.setMinimumWidth(dp(36));
        button.setPadding(dp(4), 0, dp(4), 0);
        button.setOnClickListener(listener);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                dp(38),
                dp(38));
        params.setMargins(dp(1), 0, dp(1), 0);
        parent.addView(button, params);
        return button;
    }

    private void toggleQuickEditViewPanel() {
        boolean show = quickEditViewPanel.getVisibility() != View.VISIBLE;
        quickEditViewPanel.setVisibility(show ? View.VISIBLE : View.GONE);
        quickEditViewButton.setText(show ? "▲" : "▼");
    }

    private void showSettingsMenu(View anchor) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(4), dp(8), dp(4), dp(4));

        final AlertDialog[] dialog = new AlertDialog[1];
        addSettingsSection(content, "Files", Color.rgb(45, 108, 223));
        LinearLayout recentDropdown = new LinearLayout(this);
        recentDropdown.setOrientation(LinearLayout.VERTICAL);
        recentDropdown.setVisibility(View.GONE);
        final TextView[] recentTitle = new TextView[1];
        final TextView[] recentArrow = new TextView[1];
        recentArrow[0] = addExpandableSettingsAction(content, "Recent files", "Tap to open the recent file drop-list", Color.rgb(45, 108, 223),
                () -> toggleRecentFilesDropdown(recentDropdown, recentArrow[0], dialog));
        content.addView(recentDropdown);
        addSettingsAction(content, "Copy all", "Copy the current note to clipboard", Color.rgb(45, 108, 223),
                () -> {
                    dialog[0].dismiss();
                    copyAll();
                });
        addSettingsAction(content, "Share", "Send the current note to another app", Color.rgb(45, 108, 223),
                () -> {
                    dialog[0].dismiss();
                    shareText();
                });

        addSettingsSection(content, "Info", Color.rgb(118, 78, 185));
        addSettingsAction(content, "Help", "Show shortcut and status line guide", Color.rgb(118, 78, 185),
                () -> {
                    dialog[0].dismiss();
                    showHelp(true);
                });
        addSettingsAction(content, "About", "Version and creator information", Color.rgb(118, 78, 185),
                () -> {
                    dialog[0].dismiss();
                    showAbout(true);
                });

        ScrollView scrollView = new ScrollView(this);
        scrollView.addView(content);
        dialog[0] = new AlertDialog.Builder(this)
                .setTitle("Settings")
                .setView(scrollView)
                .setNegativeButton("Close", null)
                .create();
        dialog[0].show();
    }

    private void addSettingsSection(LinearLayout parent, String title, int color) {
        TextView section = new TextView(this);
        section.setText(title);
        section.setTextColor(color);
        section.setTextSize(13);
        section.setTypeface(Typeface.DEFAULT_BOLD);
        section.setPadding(dp(8), dp(12), dp(8), dp(4));
        parent.addView(section, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private TextView addSettingsAction(LinearLayout parent, String title, String subtitle, int color, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(3), 0, dp(3));
        row.setClickable(true);
        row.setOnClickListener(v -> action.run());

        TextView stripe = new TextView(this);
        stripe.setBackgroundColor(color);
        row.addView(stripe, new LinearLayout.LayoutParams(dp(4), ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.setBackgroundColor(lighten(color));
        labels.setPadding(dp(10), dp(7), dp(10), dp(7));

        TextView titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextColor(Color.rgb(28, 32, 38));
        titleView.setTextSize(15);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        labels.addView(titleView);

        TextView subtitleView = new TextView(this);
        subtitleView.setText(subtitle);
        subtitleView.setTextColor(Color.rgb(85, 92, 105));
        subtitleView.setTextSize(12);
        labels.addView(subtitleView);

        row.addView(labels, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(dp(8), 0, dp(8), dp(4));
        parent.addView(row, params);
        return titleView;
    }

    private TextView addExpandableSettingsAction(LinearLayout parent, String title, String subtitle, int color, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(3), 0, dp(3));
        row.setClickable(true);
        row.setOnClickListener(v -> action.run());

        TextView stripe = new TextView(this);
        stripe.setBackgroundColor(color);
        row.addView(stripe, new LinearLayout.LayoutParams(dp(4), ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.setBackgroundColor(lighten(color));
        labels.setPadding(dp(10), dp(7), dp(8), dp(7));

        TextView titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextColor(Color.rgb(28, 32, 38));
        titleView.setTextSize(15);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        labels.addView(titleView);

        TextView subtitleView = new TextView(this);
        subtitleView.setText(subtitle);
        subtitleView.setTextColor(Color.rgb(85, 92, 105));
        subtitleView.setTextSize(12);
        labels.addView(subtitleView);

        row.addView(labels, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        TextView arrowView = new TextView(this);
        arrowView.setText("▼");
        arrowView.setTextColor(Color.rgb(45, 108, 223));
        arrowView.setTextSize(18);
        arrowView.setTypeface(Typeface.DEFAULT_BOLD);
        arrowView.setGravity(Gravity.CENTER);
        arrowView.setBackgroundColor(lighten(color));
        row.addView(arrowView, new LinearLayout.LayoutParams(dp(42), ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(dp(8), 0, dp(8), dp(4));
        parent.addView(row, params);
        return arrowView;
    }

    private int lighten(int color) {
        int red = Color.red(color);
        int green = Color.green(color);
        int blue = Color.blue(color);
        return Color.rgb(
                red + (255 - red) * 88 / 100,
                green + (255 - green) * 88 / 100,
                blue + (255 - blue) * 88 / 100);
    }

    private void toggleRecentFilesDropdown(LinearLayout container, TextView arrowView, AlertDialog[] ownerDialog) {
        if (container.getVisibility() == View.VISIBLE) {
            container.setVisibility(View.GONE);
            arrowView.setText("▼");
            return;
        }
        container.removeAllViews();
        ArrayList<String> uris = splitPreference(KEY_RECENT_URIS);
        ArrayList<String> titles = splitPreference(KEY_RECENT_TITLES);
        if (uris.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No recent files");
            empty.setTextColor(Color.rgb(85, 92, 105));
            empty.setTextSize(13);
            empty.setPadding(dp(22), dp(6), dp(14), dp(10));
            container.addView(empty);
        } else {
            int count = Math.min(MAX_RECENT_FILES, uris.size());
            for (int i = 0; i < count; i++) {
                Uri uri = Uri.parse(uris.get(i));
                String title = i < titles.size() && !titles.get(i).isEmpty()
                        ? titles.get(i)
                        : guessTitle(uri);
                addRecentFileRow(container, title, getFolderLocation(uri), () -> {
                    ownerDialog[0].dismiss();
                    openRecentFile(uri.toString());
                });
            }
        }
        container.setVisibility(View.VISIBLE);
        arrowView.setText("▲");
    }

    private void showHelp() {
        showHelp(false);
    }

    private void showHelp(boolean returnToSettings) {
        new AlertDialog.Builder(this)
                .setTitle("Help")
                .setView(buildHelpView())
                .setPositiveButton("OK", null)
                .setOnDismissListener(dialog -> {
                    if (returnToSettings) {
                        showSettingsMenu(null);
                    }
                })
                .show();
    }

    private void showAbout() {
        showAbout(false);
    }

    private void showAbout(boolean returnToSettings) {
        new AlertDialog.Builder(this)
                .setTitle("About")
                .setView(buildAboutView())
                .setPositiveButton("OK", null)
                .setOnDismissListener(dialog -> {
                    if (returnToSettings) {
                        showSettingsMenu(null);
                    }
                })
                .show();
    }

    private ScrollView buildHelpView() {
        LinearLayout content = makeInfoContent();
        addInfoSection(content, "1. File buttons", Color.rgb(45, 108, 223));
        addInfoBullet(content, "- N: New note");
        addInfoBullet(content, "- O: Open a text file");
        addInfoBullet(content, "- S: Save");
        addInfoBullet(content, "- SA: Save as text file");
        addInfoBullet(content, "- F: Find and replace");

        addInfoSection(content, "2. Top file title", Color.rgb(198, 90, 0));
        addInfoBullet(content, "- Tap a title: switch to that open note.");
        addInfoBullet(content, "- Long-press a clean title: close the note.");
        addInfoBullet(content, "- Long-press an unsaved title: save prompt appears first.");
        addInfoBullet(content, "- A * before the title means the note has unsaved changes.");

        addInfoSection(content, "3. Recent files list", Color.rgb(10, 122, 49));
        addInfoBullet(content, "- Open Settings > Files > Recent files.");
        addInfoBullet(content, "- Tap Recent files to expand or hide the drop-list.");
        addInfoBullet(content, "- The folder location is shown under each file name.");
        addInfoBullet(content, "- Tap a file row to open it.");
        addInfoBullet(content, "- Up to 6 recent files are shown.");

        addInfoSection(content, "4. Edit/View drop-down", Color.rgb(118, 78, 185));
        addInfoBullet(content, "- Tap ▼ before N to show edit/view buttons.");
        addInfoBullet(content, "- U: undo, R: redo.");
        addInfoBullet(content, "- Wr: word wrap, Mo: monospace.");
        addInfoBullet(content, "- T- and T+: change text size.");

        addInfoSection(content, "5. Settings groups", Color.rgb(118, 78, 185));
        addInfoBullet(content, "- Files: recent files, copy all, share.");
        addInfoBullet(content, "- Info: help and app version.");

        addInfoSection(content, "6. Language color support", Color.rgb(11, 92, 173));
        addInfoBullet(content, "- Markdown, Python, C/C++/Java/JS/TS/CSS, YAML, and TOML are color-highlighted by file name.");
        addInfoBullet(content, "- For speed, language colors run only on notes up to 250 characters.");

        addInfoSection(content, "7. Main advantages", Color.rgb(60, 110, 70));
        addInfoBullet(content, "- Local text editor with no ads.");
        addInfoBullet(content, "- Full recent filenames with folder locations.");
        addInfoBullet(content, "- Multiple open notes with title tabs.");
        addInfoBullet(content, "- Line numbers, scroll indicator, status line, word count, and character count.");
        addInfoBullet(content, "- Draft auto-save helps protect unsaved work.");
        addInfoBullet(content, "- Supports UTF-8, UTF-16, and common text files while blocking binary files.");
        return wrapInfoContent(content);
    }

    private ScrollView buildAboutView() {
        LinearLayout content = makeInfoContent();
        addInfoSection(content, "App", Color.rgb(45, 108, 223));
        addInfoBullet(content, "Notepad-- Phone");
        addInfoBullet(content, "Version: 0.1.0");
        addInfoBullet(content, "Created: 2026-05-30");
        addInfoBullet(content, "Creator: Pearlong");

        addInfoSection(content, "Purpose", Color.rgb(10, 122, 49));
        addInfoBullet(content, "A small local text editor for Android.");
        addInfoBullet(content, "Built for quick notes, text files, drafts, and lightweight code viewing.");

        addInfoSection(content, "Highlights", Color.rgb(198, 90, 0));
        addInfoBullet(content, "- No ads");
        addInfoBullet(content, "- Local file open/save");
        addInfoBullet(content, "- Recent files with folder paths");
        addInfoBullet(content, "- Multiple open notes");
        addInfoBullet(content, "- Line numbers and status details");
        return wrapInfoContent(content);
    }

    private LinearLayout makeInfoContent() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(4), dp(8), dp(4), dp(4));
        return content;
    }

    private ScrollView wrapInfoContent(LinearLayout content) {
        ScrollView scrollView = new ScrollView(this);
        scrollView.addView(content);
        return scrollView;
    }

    private void addInfoSection(LinearLayout parent, String title, int color) {
        TextView section = new TextView(this);
        section.setText(title);
        section.setTextColor(Color.WHITE);
        section.setTextSize(14);
        section.setTypeface(Typeface.DEFAULT_BOLD);
        section.setBackgroundColor(color);
        section.setPadding(dp(10), dp(6), dp(10), dp(6));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(dp(8), dp(8), dp(8), dp(2));
        parent.addView(section, params);
    }

    private void addInfoBullet(LinearLayout parent, String text) {
        TextView item = new TextView(this);
        item.setText(text);
        item.setTextColor(Color.rgb(38, 42, 50));
        item.setTextSize(13);
        item.setPadding(dp(14), dp(3), dp(14), dp(3));
        parent.addView(item, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void showRecentFiles() {
        ArrayList<String> uris = splitPreference(KEY_RECENT_URIS);
        ArrayList<String> titles = splitPreference(KEY_RECENT_TITLES);
        if (uris.isEmpty()) {
            toast("No recent files");
            return;
        }

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(4), dp(8), dp(4), dp(4));

        final AlertDialog[] dialog = new AlertDialog[1];
        int count = Math.min(MAX_RECENT_FILES, uris.size());
        for (int i = 0; i < count; i++) {
            Uri uri = Uri.parse(uris.get(i));
            String title = i < titles.size() && !titles.get(i).isEmpty()
                    ? titles.get(i)
                    : guessTitle(uri);
            addRecentFileRow(list, title, getFolderLocation(uri), () -> {
                dialog[0].dismiss();
                openRecentFile(uri.toString());
            });
        }

        ScrollView scrollView = new ScrollView(this);
        scrollView.addView(list);
        dialog[0] = new AlertDialog.Builder(this)
                .setTitle("Recent files")
                .setView(scrollView)
                .setNegativeButton("Cancel", null)
                .create();
        dialog[0].show();
    }

    private void addRecentFileRow(LinearLayout parent, String title, String folder, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(12), dp(9), dp(12), dp(9));
        row.setBackgroundColor(Color.rgb(243, 247, 255));
        row.setClickable(true);
        row.setOnClickListener(v -> action.run());

        TextView titleView = new TextView(this);
        titleView.setText(sanitizeTitleFallback(title));
        titleView.setTextColor(Color.rgb(25, 30, 38));
        titleView.setTextSize(15);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setSingleLine(false);
        row.addView(titleView);

        TextView folderView = new TextView(this);
        folderView.setText(folder);
        folderView.setTextColor(Color.rgb(85, 92, 105));
        folderView.setTextSize(12);
        folderView.setSingleLine(false);
        row.addView(folderView);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(dp(8), 0, dp(8), dp(6));
        parent.addView(row, params);
    }

    private String getFolderLocation(Uri uri) {
        if (uri == null) {
            return "Unknown location";
        }
        String path = Uri.decode(uri.getPath());
        if (path == null || path.trim().isEmpty()) {
            return uri.getScheme() + "://" + uri.getAuthority();
        }
        if (path.startsWith("/document/")) {
            return formatDocumentFolder(path.substring("/document/".length()));
        }
        int slash = path.lastIndexOf('/');
        if (slash > 0) {
            return path.substring(0, slash);
        }
        return uri.getScheme() + "://" + uri.getAuthority();
    }

    private String formatDocumentFolder(String documentPath) {
        int colon = documentPath.indexOf(':');
        if (colon >= 0) {
            String volume = documentPath.substring(0, colon);
            String relativePath = documentPath.substring(colon + 1);
            int slash = relativePath.lastIndexOf('/');
            String folder = slash > 0 ? relativePath.substring(0, slash) : "";
            String volumeLabel = "primary".equalsIgnoreCase(volume) ? "Internal storage" : volume;
            return folder.isEmpty() ? volumeLabel : volumeLabel + "/" + folder;
        }
        int slash = documentPath.lastIndexOf('/');
        if (slash > 0) {
            return documentPath.substring(0, slash);
        }
        return documentPath;
    }

    private void openRecentFile(String uriString) {
        try {
            openUri(Uri.parse(uriString));
        } catch (IOException e) {
            toast("Cannot open recent file: " + e.getMessage());
        }
    }

    private void rememberRecent(Uri uri, String title) {
        if (uri == null) {
            return;
        }
        String uriString = uri.toString();
        ArrayList<String> uris = splitPreference(KEY_RECENT_URIS);
        ArrayList<String> titles = splitPreference(KEY_RECENT_TITLES);
        for (int i = uris.size() - 1; i >= 0; i--) {
            if (uris.get(i).equals(uriString)) {
                uris.remove(i);
                if (i < titles.size()) {
                    titles.remove(i);
                }
            }
        }
        uris.add(0, uriString);
        titles.add(0, sanitizePreferenceValue(title));
        while (uris.size() > MAX_RECENT_FILES) {
            uris.remove(uris.size() - 1);
        }
        while (titles.size() > MAX_RECENT_FILES) {
            titles.remove(titles.size() - 1);
        }
        preferences.edit()
                .putString(KEY_RECENT_URIS, joinPreference(uris))
                .putString(KEY_RECENT_TITLES, joinPreference(titles))
                .apply();
    }

    private ArrayList<String> splitPreference(String key) {
        ArrayList<String> values = new ArrayList<>();
        String stored = preferences.getString(key, "");
        if (stored == null || stored.isEmpty()) {
            return values;
        }
        String[] parts = stored.split("\n", -1);
        for (String part : parts) {
            if (!part.isEmpty()) {
                values.add(part);
            }
        }
        return values;
    }

    private String joinPreference(ArrayList<String> values) {
        StringBuilder builder = new StringBuilder();
        for (String value : values) {
            if (builder.length() > 0) {
                builder.append('\n');
            }
            builder.append(sanitizePreferenceValue(value));
        }
        return builder.toString();
    }

    private String sanitizePreferenceValue(String value) {
        return value == null ? "" : value.replace('\n', ' ').replace('\r', ' ');
    }

    private EditText smallInput(String hint) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint(hint);
        input.setTextSize(14);
        input.setPadding(dp(8), 0, dp(8), 0);
        return input;
    }

    private void loadDraft() {
        if (loadOpenDocuments()) {
            return;
        }
        String savedTitle = preferences.getString(KEY_TITLE, "Untitled");
        String uri = preferences.getString(KEY_URI, null);
        currentUri = uri == null || uri.isEmpty() ? null : Uri.parse(uri);
        currentTitle = currentUri == null ? savedTitle : guessTitle(currentUri, savedTitle);
        dirty = preferences.getBoolean(KEY_DIRTY, false);
        openDocuments.clear();
        openDocuments.add(new OpenDocument(currentUri, currentTitle, preferences.getString(KEY_DRAFT, ""), dirty));
        activeDocumentIndex = 0;
        setEditorText(preferences.getString(KEY_DRAFT, ""));
        updateTitle();
    }

    private void saveDraft() {
        if (editor == null) {
            return;
        }
        syncActiveDocument();
        saveOpenDocuments();
        preferences.edit()
                .putString(KEY_DRAFT, editor.getText().toString())
                .putString(KEY_TITLE, currentTitle)
                .putString(KEY_URI, currentUri == null ? "" : currentUri.toString())
                .putBoolean(KEY_DIRTY, dirty)
                .apply();
    }

    private boolean loadOpenDocuments() {
        String stored = preferences.getString(KEY_OPEN_DOCUMENTS, "");
        if (stored == null || stored.isEmpty()) {
            return false;
        }
        try {
            JSONArray array = new JSONArray(stored);
            if (array.length() == 0) {
                return false;
            }
            openDocuments.clear();
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.getJSONObject(i);
                String uriString = item.optString("uri", "");
                Uri uri = uriString.isEmpty() ? null : Uri.parse(uriString);
                String title = item.optString("title", "Untitled");
                String text = decodeStoredText(item.optString("text", ""));
                boolean documentDirty = item.optBoolean("dirty", false);
                openDocuments.add(new OpenDocument(uri, title, text, documentDirty));
            }
            activeDocumentIndex = Math.max(0, Math.min(
                    preferences.getInt(KEY_ACTIVE_DOCUMENT_INDEX, 0),
                    openDocuments.size() - 1));
            OpenDocument active = openDocuments.get(activeDocumentIndex);
            currentUri = active.uri;
            currentTitle = active.title;
            dirty = active.dirty;
            setEditorText(active.text == null ? "" : active.text);
            updateTitle();
            return true;
        } catch (JSONException | IllegalArgumentException e) {
            preferences.edit()
                    .remove(KEY_OPEN_DOCUMENTS)
                    .remove(KEY_ACTIVE_DOCUMENT_INDEX)
                    .apply();
            return false;
        }
    }

    private void saveOpenDocuments() {
        JSONArray array = new JSONArray();
        try {
            for (OpenDocument document : openDocuments) {
                JSONObject item = new JSONObject();
                item.put("uri", document.uri == null ? "" : document.uri.toString());
                item.put("title", document.title == null ? "Untitled" : document.title);
                item.put("text", encodeStoredText(document.text == null ? "" : document.text));
                item.put("dirty", document.dirty);
                array.put(item);
            }
            preferences.edit()
                    .putString(KEY_OPEN_DOCUMENTS, array.toString())
                    .putInt(KEY_ACTIVE_DOCUMENT_INDEX, Math.max(0, activeDocumentIndex))
                    .apply();
        } catch (JSONException ignored) {
            // JSONObject only throws for unsupported values; all stored values are strings/booleans.
        }
    }

    private String encodeStoredText(String text) {
        return Base64.encodeToString(text.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
    }

    private String decodeStoredText(String encoded) {
        if (encoded == null || encoded.isEmpty()) {
            return "";
        }
        byte[] bytes = Base64.decode(encoded, Base64.NO_WRAP);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null || intent.getData() == null) {
            return;
        }
        Uri uri = intent.getData();
        try {
            openUri(uri);
        } catch (IOException e) {
            toast("Cannot open file: " + e.getMessage());
        }
    }

    private void newDocument() {
        syncActiveDocument();
        currentUri = null;
        currentTitle = "Untitled";
        dirty = false;
        undoStack.clear();
        redoStack.clear();
        openDocuments.add(new OpenDocument(currentUri, currentTitle, "", dirty));
        activeDocumentIndex = openDocuments.size() - 1;
        scrollTitlesToEnd = true;
        setEditorText("");
        updateTitle();
        saveDraft();
        toast("New note");
    }

    private void openDocumentPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        startActivityForResult(intent, REQUEST_OPEN);
    }

    private void saveDocument() {
        if (currentUri == null) {
            saveAsDocument();
            return;
        }
        try {
            writeUri(currentUri, editor.getText().toString());
            setDirty(false);
            rememberRecent(currentUri, currentTitle);
            saveDraft();
            toast("Saved");
        } catch (IOException e) {
            toast("Save failed: " + e.getMessage());
        }
    }

    private void saveAsDocument() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        pendingSaveAsTitle = getDefaultSaveTitle();
        intent.putExtra(Intent.EXTRA_TITLE, pendingSaveAsTitle);
        startActivityForResult(intent, REQUEST_SAVE_AS);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }

        Uri uri = data.getData();
        try {
            if (requestCode == REQUEST_OPEN) {
                persistUriPermission(data, uri);
                openUri(uri);
            } else if (requestCode == REQUEST_SAVE_AS) {
                persistUriPermission(data, uri);
                writeUri(uri, editor.getText().toString());
                currentUri = uri;
                currentTitle = guessTitle(uri, pendingSaveAsTitle);
                setDirty(false);
                syncActiveDocument();
                rememberRecent(uri, currentTitle);
                updateTitle();
                saveDraft();
                toast("Saved");
            }
        } catch (IOException e) {
            toast("File error: " + e.getMessage());
        }
    }

    private void openUri(Uri uri) throws IOException {
        for (int i = 0; i < openDocuments.size(); i++) {
            OpenDocument document = openDocuments.get(i);
            if (document.uri != null && document.uri.equals(uri)) {
                switchToDocument(i, true);
                toast("Opened " + currentTitle);
                return;
            }
        }
        syncActiveDocument();
        String title = guessTitle(uri);
        String text = readUri(uri);
        currentUri = uri;
        currentTitle = title;
        openDocuments.add(new OpenDocument(uri, title, text, false));
        activeDocumentIndex = openDocuments.size() - 1;
        scrollTitlesToEnd = true;
        setEditorText(text, true);
        setDirty(false);
        undoStack.clear();
        redoStack.clear();
        rememberRecent(uri, title);
        updateTitle();
        saveDraft();
        toast("Opened " + currentTitle);
    }

    private void persistUriPermission(Intent data, Uri uri) {
        int flags = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        if (flags == 0) {
            return;
        }
        try {
            getContentResolver().takePersistableUriPermission(uri, flags);
        } catch (SecurityException ignored) {
            // Some providers grant one-time access only.
        }
    }

    private String readUri(Uri uri) throws IOException {
        byte[] bytes;
        try (InputStream input = getContentResolver().openInputStream(uri)) {
            if (input == null) {
                throw new IOException("empty stream");
            }
            bytes = readAllBytes(input);
        }
        if (bytes.length == 0) {
            return "";
        }

        TextEncoding encoding = detectTextEncoding(bytes);
        if ((encoding == null || !isUtf16(encoding.charset)) && looksBinary(bytes)) {
            throw new IOException("binary file is not supported");
        }
        if (encoding == null) {
            encoding = new TextEncoding(StandardCharsets.ISO_8859_1, 0);
        }
        return decodeBytes(bytes, encoding);
    }

    private boolean isUtf16(Charset charset) {
        return StandardCharsets.UTF_16LE.equals(charset) || StandardCharsets.UTF_16BE.equals(charset);
    }

    private byte[] readAllBytes(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    private TextEncoding detectTextEncoding(byte[] bytes) {
        if (startsWith(bytes, 0xEF, 0xBB, 0xBF)) {
            return new TextEncoding(StandardCharsets.UTF_8, 3);
        }
        if (startsWith(bytes, 0xFF, 0xFE)) {
            return new TextEncoding(StandardCharsets.UTF_16LE, 2);
        }
        if (startsWith(bytes, 0xFE, 0xFF)) {
            return new TextEncoding(StandardCharsets.UTF_16BE, 2);
        }
        TextEncoding utf16 = detectUtf16WithoutBom(bytes);
        if (utf16 != null) {
            return utf16;
        }
        if (canDecode(bytes, StandardCharsets.UTF_8, 0)) {
            return new TextEncoding(StandardCharsets.UTF_8, 0);
        }
        return null;
    }

    private TextEncoding detectUtf16WithoutBom(byte[] bytes) {
        int pairs = Math.min(bytes.length / 2, 512);
        if (pairs < 8) {
            return null;
        }
        int evenZero = 0;
        int oddZero = 0;
        for (int i = 0; i < pairs * 2; i += 2) {
            if (bytes[i] == 0) {
                evenZero++;
            }
            if (bytes[i + 1] == 0) {
                oddZero++;
            }
        }
        if (oddZero > pairs * 0.35 && evenZero < pairs * 0.05) {
            return new TextEncoding(StandardCharsets.UTF_16LE, 0);
        }
        if (evenZero > pairs * 0.35 && oddZero < pairs * 0.05) {
            return new TextEncoding(StandardCharsets.UTF_16BE, 0);
        }
        return null;
    }

    private boolean looksBinary(byte[] bytes) {
        int sample = Math.min(bytes.length, 4096);
        int controlCount = 0;
        for (int i = 0; i < sample; i++) {
            int value = bytes[i] & 0xFF;
            if (value == 0) {
                return true;
            }
            if (value < 32 && value != '\t' && value != '\n' && value != '\r'
                    && value != '\f' && value != '\b') {
                controlCount++;
            }
        }
        return controlCount > sample * 0.02;
    }

    private boolean startsWith(byte[] bytes, int... prefix) {
        if (bytes.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if ((bytes[i] & 0xFF) != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    private boolean canDecode(byte[] bytes, Charset charset, int offset) {
        try {
            decodeBytes(bytes, new TextEncoding(charset, offset));
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private String decodeBytes(byte[] bytes, TextEncoding encoding) throws IOException {
        CharsetDecoder decoder = encoding.charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            CharBuffer chars = decoder.decode(ByteBuffer.wrap(bytes, encoding.offset, bytes.length - encoding.offset));
            return chars.toString();
        } catch (CharacterCodingException e) {
            throw new IOException("cannot decode text content", e);
        }
    }

    private void writeUri(Uri uri, String text) throws IOException {
        try (OutputStream output = getContentResolver().openOutputStream(uri, "wt")) {
            if (output == null) {
                throw new IOException("empty stream");
            }
            output.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private String guessTitle(Uri uri) {
        return guessTitle(uri, "Untitled");
    }

    private String guessTitle(Uri uri, String fallbackTitle) {
        String displayName = queryDisplayName(uri);
        if (isUsableTitle(displayName)) {
            return displayName.trim();
        }
        String last = uri.getLastPathSegment();
        if (last == null || last.trim().isEmpty()) {
            return sanitizeTitleFallback(fallbackTitle);
        }
        int slash = last.lastIndexOf('/');
        String title = slash >= 0 ? last.substring(slash + 1) : last;
        return isUsableTitle(title) ? title.trim() : sanitizeTitleFallback(fallbackTitle);
    }

    private String sanitizeTitleFallback(String fallbackTitle) {
        return isUsableTitle(fallbackTitle) ? fallbackTitle.trim() : "Untitled";
    }

    private boolean isUsableTitle(String title) {
        if (title == null) {
            return false;
        }
        String trimmed = title.trim();
        return !trimmed.isEmpty() && !trimmed.matches("\\d+");
    }

    private String getDefaultSaveTitle() {
        return currentTitle == null || currentTitle.trim().isEmpty() || currentTitle.equals("Untitled")
                ? "note.txt"
                : currentTitle;
    }

    private String queryDisplayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(
                uri,
                new String[]{OpenableColumns.DISPLAY_NAME},
                null,
                null,
                null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) {
                    return cursor.getString(index);
                }
            }
        } catch (Exception ignored) {
            // Some providers expose only a path segment.
        }
        return null;
    }

    private void toggleFindPanel() {
        boolean show = findPanel.getVisibility() != View.VISIBLE;
        findPanel.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            findInput.requestFocus();
            showKeyboard(findInput);
        }
    }

    private void findNext() {
        String needle = findInput.getText().toString();
        if (needle.isEmpty()) {
            toast("Enter search text");
            return;
        }

        String haystack = editor.getText().toString();
        int start = Math.max(editor.getSelectionEnd(), 0);
        int index = haystack.indexOf(needle, start);
        if (index < 0 && start > 0) {
            index = haystack.indexOf(needle);
        }
        if (index < 0) {
            toast("No match");
            return;
        }
        editor.requestFocus();
        editor.setSelection(index, index + needle.length());
        updateFindHighlights(index, index + needle.length());
        updateStatus();
    }

    private void findPrevious() {
        String needle = findInput.getText().toString();
        if (needle.isEmpty()) {
            toast("Enter search text");
            return;
        }

        String haystack = editor.getText().toString();
        int start = Math.max(editor.getSelectionStart(), 0) - 1;
        int index = start >= 0 ? haystack.lastIndexOf(needle, start) : -1;
        if (index < 0 && !haystack.isEmpty()) {
            index = haystack.lastIndexOf(needle);
        }
        if (index < 0) {
            toast("No match");
            return;
        }
        editor.requestFocus();
        editor.setSelection(index, index + needle.length());
        updateFindHighlights(index, index + needle.length());
        updateStatus();
    }

    private void updateFindHighlights(int currentStart, int currentEnd) {
        if (editor == null || findInput == null) {
            return;
        }
        Editable editable = editor.getText();
        clearFindHighlights(editable);
        String needle = findInput.getText().toString();
        if (needle.isEmpty()) {
            return;
        }

        String text = editable.toString();
        int index = 0;
        findHighlighting = true;
        try {
            while ((index = text.indexOf(needle, index)) >= 0) {
                boolean current = index == currentStart && index + needle.length() == currentEnd;
                int color = current ? Color.rgb(255, 195, 64) : Color.rgb(255, 239, 176);
                editable.setSpan(new BackgroundColorSpan(color), index, index + needle.length(),
                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                index += needle.length();
            }
        } finally {
            findHighlighting = false;
        }
    }

    private void clearFindHighlights() {
        if (editor != null) {
            clearFindHighlights(editor.getText());
        }
    }

    private void clearFindHighlights(Editable editable) {
        BackgroundColorSpan[] spans = editable.getSpans(0, editable.length(), BackgroundColorSpan.class);
        for (BackgroundColorSpan span : spans) {
            editable.removeSpan(span);
        }
    }

    private void replaceCurrent() {
        String needle = findInput.getText().toString();
        if (needle.isEmpty()) {
            toast("Enter search text");
            return;
        }

        int start = editor.getSelectionStart();
        int end = editor.getSelectionEnd();
        String selected = start >= 0 && end >= start
                ? editor.getText().subSequence(start, end).toString()
                : "";
        if (!selected.equals(needle)) {
            findNext();
            return;
        }

        editor.getText().replace(start, end, replaceInput.getText().toString());
        findNext();
    }

    private void replaceAll() {
        String needle = findInput.getText().toString();
        if (needle.isEmpty()) {
            toast("Enter search text");
            return;
        }

        String text = editor.getText().toString();
        String replacement = replaceInput.getText().toString();
        int count = countMatches(text, needle);
        if (count == 0) {
            toast("No match");
            return;
        }
        pushUndo(text);
        setEditorText(text.replace(needle, replacement));
        setDirty(true);
        redoStack.clear();
        toast(String.format(Locale.US, "Replaced %d", count));
    }

    private int countMatches(String text, String needle) {
        int count = 0;
        int index = 0;
        while ((index = text.indexOf(needle, index)) >= 0) {
            count++;
            index += needle.length();
        }
        return count;
    }

    private void undo() {
        if (undoStack.isEmpty()) {
            toast("Nothing to undo");
            return;
        }
        redoStack.push(editor.getText().toString());
        setEditorText(undoStack.pop());
    }

    private void redo() {
        if (redoStack.isEmpty()) {
            toast("Nothing to redo");
            return;
        }
        undoStack.push(editor.getText().toString());
        setEditorText(redoStack.pop());
    }

    private void pushUndo(String value) {
        if (!undoStack.isEmpty() && undoStack.peek().equals(value)) {
            return;
        }
        undoStack.push(value);
        while (undoStack.size() > MAX_HISTORY) {
            undoStack.removeLast();
        }
    }

    private void setEditorText(String value) {
        setEditorText(value, false);
    }

    private void setEditorText(String value, boolean moveToStart) {
        internalChange = true;
        editor.setText(value);
        editor.setSelection(0);
        moveEditorToStart();
        internalChange = false;
        updateStatus();
        scheduleHighlighting();
    }

    private void moveEditorToStart() {
        if (editor == null) {
            return;
        }
        editor.setSelection(0);
        editor.scrollTo(0, 0);
        editor.post(() -> {
            editor.setSelection(0);
            editor.scrollTo(0, 0);
        });
        editor.postDelayed(() -> {
            editor.setSelection(0);
            editor.scrollTo(0, 0);
            updateStatus();
        }, 100);
    }

    private void setDirty(boolean dirty) {
        if (this.dirty == dirty) {
            return;
        }
        this.dirty = dirty;
        if (activeDocumentIndex >= 0 && activeDocumentIndex < openDocuments.size()) {
            openDocuments.get(activeDocumentIndex).dirty = dirty;
        }
        updateTitle();
        saveDraft();
    }

    private void updateTitle() {
        if (titleView == null) {
            return;
        }
        titleView.setText(dirty ? "*" + currentTitle : currentTitle);
        renderOpenDocuments();
        scheduleHighlighting();
    }

    private void renderOpenDocuments() {
        if (titleStrip == null) {
            return;
        }
        titleStrip.removeAllViews();
        if (openDocuments.isEmpty()) {
            titleStrip.addView(makeTitleChip("Untitled", true, 0));
            return;
        }
        for (int i = 0; i < openDocuments.size(); i++) {
            OpenDocument document = openDocuments.get(i);
            if (i > 0) {
                TextView separator = new TextView(this);
                separator.setText("|");
                separator.setTextSize(16);
                separator.setTextColor(Color.rgb(120, 130, 145));
                separator.setGravity(Gravity.CENTER);
                separator.setPadding(dp(3), 0, dp(3), 0);
                titleStrip.addView(separator, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            TextView chip = makeTitleChip(formatTitle(document), i == activeDocumentIndex, i);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            params.setMargins(0, 0, dp(2), 0);
            titleStrip.addView(chip, params);
        }
        if (titleScroll != null && scrollTitlesToEnd) {
            scrollTitlesToEnd = false;
            titleScroll.post(() -> {
                if (titleScroll != null && titleStrip != null) {
                    titleScroll.smoothScrollTo(Math.max(0, titleStrip.getWidth() - titleScroll.getWidth()), 0);
                }
            });
        }
    }

    private TextView makeTitleChip(String text, boolean active, int index) {
        TextView chip = new TextView(this);
        chip.setText(text);
        chip.setTextSize(active ? 16 : 14);
        chip.setTypeface(Typeface.DEFAULT_BOLD);
        chip.setSingleLine(true);
        chip.setTextColor(active ? Color.WHITE : Color.rgb(45, 55, 70));
        chip.setBackgroundColor(active ? Color.rgb(45, 108, 223) : Color.rgb(225, 231, 242));
        chip.setPadding(dp(10), dp(5), dp(10), dp(5));
        chip.setMinWidth(dp(58));
        chip.setMaxWidth(dp(132));
        chip.setContentDescription(text);
        chip.setOnClickListener(v -> switchToDocument(index));
        chip.setOnLongClickListener(v -> {
            switchToDocument(index);
            handleTitleLongPress();
            return true;
        });
        return chip;
    }

    private String formatTitle(OpenDocument document) {
        String title = document.title == null || document.title.isEmpty() ? "Untitled" : document.title;
        String shortTitle = limitTitle(title);
        return document.dirty ? "*" + shortTitle : shortTitle;
    }

    private String limitTitle(String title) {
        if (title.length() <= MAX_TITLE_CHARS) {
            return title;
        }
        return title.substring(0, MAX_TITLE_CHARS);
    }

    private void handleTitleLongPress() {
        if (dirty) {
            confirmUnsavedChanges(
                    "Close modified note?",
                    "Save changes to " + currentTitle + " before closing?",
                    () -> {
                        saveDocument();
                        if (!dirty) {
                            closeCurrentDocument();
                        }
                    },
                    this::closeCurrentDocument);
        } else {
            closeCurrentDocument();
        }
    }

    private void confirmUnsavedChanges(String title, String message, Runnable saveAction, Runnable discardAction) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("Save", (dialog, which) -> saveAction.run())
                .setNegativeButton("Discard", (dialog, which) -> discardAction.run())
                .setNeutralButton("Cancel", null)
                .show();
    }

    private void closeCurrentDocument() {
        if (activeDocumentIndex < 0 || activeDocumentIndex >= openDocuments.size()) {
            newDocument();
            return;
        }
        openDocuments.remove(activeDocumentIndex);
        if (openDocuments.isEmpty()) {
            currentUri = null;
            currentTitle = "Untitled";
            dirty = false;
            openDocuments.add(new OpenDocument(currentUri, currentTitle, "", dirty));
            activeDocumentIndex = 0;
            setEditorText("");
        } else {
            int nextIndex = Math.min(activeDocumentIndex, openDocuments.size() - 1);
            activeDocumentIndex = -1;
            switchToDocument(nextIndex);
        }
        undoStack.clear();
        redoStack.clear();
        updateTitle();
        saveDraft();
        toast("Closed");
    }

    private void switchToDocument(int index) {
        switchToDocument(index, false);
    }

    private void switchToDocument(int index, boolean moveToStart) {
        if (index < 0 || index >= openDocuments.size() || index == activeDocumentIndex) {
            if (moveToStart && index == activeDocumentIndex) {
                moveEditorToStart();
            }
            return;
        }
        syncActiveDocument();
        OpenDocument document = openDocuments.get(index);
        activeDocumentIndex = index;
        currentUri = document.uri;
        currentTitle = document.title;
        dirty = document.dirty;
        undoStack.clear();
        redoStack.clear();
        setEditorText(document.text == null ? "" : document.text, moveToStart);
        updateTitle();
        saveDraft();
    }

    private void syncActiveDocument() {
        if (editor == null || activeDocumentIndex < 0 || activeDocumentIndex >= openDocuments.size()) {
            return;
        }
        OpenDocument document = openDocuments.get(activeDocumentIndex);
        document.uri = currentUri;
        document.title = currentTitle;
        document.text = editor.getText().toString();
        document.dirty = dirty;
    }

    private void scheduleHighlighting() {
        if (editor == null) {
            return;
        }
        editor.removeCallbacks(this::applySyntaxHighlighting);
        editor.postDelayed(this::applySyntaxHighlighting, 120);
    }

    private void applySyntaxHighlighting() {
        if (editor == null || highlighting) {
            return;
        }
        Editable editable = editor.getText();
        clearSyntaxSpans(editable);
        if (editable.length() == 0 || editable.length() > HIGHLIGHT_LIMIT) {
            return;
        }

        String language = detectLanguage();
        if (language.isEmpty()) {
            return;
        }

        highlighting = true;
        try {
            String text = editable.toString();
            switch (language) {
                case "markdown":
                    highlightMarkdown(editable, text);
                    break;
                case "python":
                    highlightCode(editable, text,
                            "\\b(and|as|assert|async|await|break|class|continue|def|del|elif|else|except|False|finally|for|from|global|if|import|in|is|lambda|None|nonlocal|not|or|pass|raise|return|True|try|while|with|yield)\\b",
                            "#.*$");
                    break;
                case "c":
                    highlightCode(editable, text,
                            "\\b(auto|break|case|char|const|continue|default|do|double|else|enum|extern|float|for|if|inline|int|long|return|short|signed|sizeof|static|struct|switch|typedef|union|unsigned|void|volatile|while|class|public|private|protected|namespace|using|template|typename|include|define)\\b",
                            "//.*$|/\\*[\\s\\S]*?\\*/");
                    break;
                case "yaml":
                    highlightYaml(editable, text);
                    break;
                case "toml":
                    highlightToml(editable, text);
                    break;
                default:
                    break;
            }
        } finally {
            highlighting = false;
        }
    }

    private void clearSyntaxSpans(Editable editable) {
        ForegroundColorSpan[] colorSpans = editable.getSpans(0, editable.length(), ForegroundColorSpan.class);
        for (ForegroundColorSpan span : colorSpans) {
            editable.removeSpan(span);
        }
        StyleSpan[] styleSpans = editable.getSpans(0, editable.length(), StyleSpan.class);
        for (StyleSpan span : styleSpans) {
            editable.removeSpan(span);
        }
    }

    private String detectLanguage() {
        String title = currentTitle == null ? "" : currentTitle.toLowerCase(Locale.US);
        if (title.endsWith(".md") || title.endsWith(".markdown")) {
            return "markdown";
        }
        if (title.endsWith(".py") || title.endsWith(".pyw")) {
            return "python";
        }
        if (title.endsWith(".c") || title.endsWith(".h") || title.endsWith(".cpp")
                || title.endsWith(".hpp") || title.endsWith(".cc") || title.endsWith(".java")
                || title.endsWith(".js") || title.endsWith(".ts") || title.endsWith(".css")) {
            return "c";
        }
        if (title.endsWith(".yml") || title.endsWith(".yaml")) {
            return "yaml";
        }
        if (title.endsWith(".toml")) {
            return "toml";
        }
        return "";
    }

    private void highlightMarkdown(Editable editable, String text) {
        applyPattern(editable, text, "(?m)^#{1,6}\\s.+$", COLOR_SECTION, true);
        applyPattern(editable, text, "(?m)^\\s*[-*+]\\s+", COLOR_KEYWORD, false);
        applyPattern(editable, text, "`[^`]+`|```[\\s\\S]*?```", COLOR_STRING, false);
        applyPattern(editable, text, "\\*\\*[^*]+\\*\\*|__[^_]+__", COLOR_KEYWORD, true);
        applyPattern(editable, text, "\\[[^\\]]+\\]\\([^\\)]+\\)", COLOR_KEYWORD, false);
    }

    private void highlightCode(Editable editable, String text, String keywordPattern, String commentPattern) {
        applyPattern(editable, text, commentPattern, COLOR_COMMENT, false);
        applyPattern(editable, text, "\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'", COLOR_STRING, false);
        applyPattern(editable, text, "\\b\\d+(?:\\.\\d+)?\\b", COLOR_NUMBER, false);
        applyPattern(editable, text, keywordPattern, COLOR_KEYWORD, true);
    }

    private void highlightYaml(Editable editable, String text) {
        applyPattern(editable, text, "(?m)#.*$", COLOR_COMMENT, false);
        applyPattern(editable, text, "(?m)^\\s*[-]?\\s*[A-Za-z0-9_.-]+(?=\\s*:)", COLOR_KEYWORD, true);
        applyPattern(editable, text, "\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'", COLOR_STRING, false);
        applyPattern(editable, text, "\\b(true|false|null|yes|no|on|off|\\d+(?:\\.\\d+)?)\\b", COLOR_NUMBER, false);
    }

    private void highlightToml(Editable editable, String text) {
        applyPattern(editable, text, "(?m)#.*$", COLOR_COMMENT, false);
        applyPattern(editable, text, "(?m)^\\s*\\[[^\\]]+\\]", COLOR_SECTION, true);
        applyPattern(editable, text, "(?m)^\\s*[A-Za-z0-9_.-]+(?=\\s*=)", COLOR_KEYWORD, true);
        applyPattern(editable, text, "\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'", COLOR_STRING, false);
        applyPattern(editable, text, "\\b(true|false|\\d+(?:\\.\\d+)?)\\b", COLOR_NUMBER, false);
    }

    private void applyPattern(Editable editable, String text, String regex, int color, boolean bold) {
        Matcher matcher = Pattern.compile(regex, Pattern.MULTILINE).matcher(text);
        while (matcher.find()) {
            editable.setSpan(new ForegroundColorSpan(color), matcher.start(), matcher.end(),
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (bold) {
                editable.setSpan(new StyleSpan(Typeface.BOLD), matcher.start(), matcher.end(),
                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
    }

    private void toggleWrap() {
        wordWrap = !wordWrap;
        editor.setHorizontallyScrolling(!wordWrap);
        toast(wordWrap ? "Word wrap on" : "Word wrap off");
    }

    private void toggleMonospace() {
        monospace = !monospace;
        editor.setTypeface(monospace ? Typeface.MONOSPACE : Typeface.DEFAULT);
        if (lineNumberView != null) {
            lineNumberView.setTypeface(monospace ? Typeface.MONOSPACE : Typeface.DEFAULT);
        }
        toast(monospace ? "Monospace on" : "Monospace off");
    }

    private void changeTextSize(int delta) {
        textSizeSp = Math.max(12, Math.min(28, textSizeSp + delta));
        editor.setTextSize(textSizeSp);
        if (lineNumberView != null) {
            lineNumberView.setTextSizeSp(Math.max(10, textSizeSp - 3));
        }
        updateStatus();
    }

    private void copyAll() {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText(currentTitle, editor.getText().toString()));
        toast("Copied all");
    }

    private void shareText() {
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, editor.getText().toString());
        startActivity(Intent.createChooser(intent, "Share note"));
    }

    private void updateStatus() {
        if (editor == null || statusView == null) {
            return;
        }
        String text = editor.getText().toString();
        int selection = Math.max(0, editor.getSelectionStart());
        int line = 1;
        int column = 1;
        for (int i = 0; i < selection && i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                line++;
                column = 1;
            } else {
                column++;
            }
        }
        int lines = countLines(text);
        updateLineNumbers();
        int words = countWords(text);
        String dirtyMark = currentUri == null ? "draft" : "file";
        if (dirty) {
            dirtyMark += " modified";
        }
        statusView.setText(String.format(
                Locale.US,
                "Ln %d, Col %d  |  %d lines  %d words  %d chars  |  %s  |  %dsp",
                line,
                column,
                lines,
                words,
                text.length(),
                dirtyMark,
                textSizeSp));
    }

    private int countLines(String text) {
        if (text.isEmpty()) {
            return 1;
        }
        int lines = 1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                lines++;
            }
        }
        return lines;
    }

    private void updateLineNumbers() {
        if (lineNumberView == null) {
            return;
        }
        lineNumberView.refresh();
    }

    private static class TextEncoding {
        final Charset charset;
        final int offset;

        TextEncoding(Charset charset, int offset) {
            this.charset = charset;
            this.offset = offset;
        }
    }

    private int countWords(String text) {
        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return 0;
        }
        return trimmed.split("\\s+").length;
    }

    private void showKeyboard(View view) {
        view.postDelayed(() -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT);
            }
        }, 120);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private int getTopInset(WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return insets.getInsets(WindowInsets.Type.statusBars()).top;
        }
        return insets.getSystemWindowInsetTop();
    }

    private int getLeftInset(WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            int navigation = insets.getInsets(WindowInsets.Type.navigationBars()).left;
            int system = insets.getInsets(WindowInsets.Type.systemBars()).left;
            return Math.max(navigation, system);
        }
        return insets.getSystemWindowInsetLeft();
    }

    private int getRightInset(WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            int navigation = insets.getInsets(WindowInsets.Type.navigationBars()).right;
            int system = insets.getInsets(WindowInsets.Type.systemBars()).right;
            return Math.max(navigation, system);
        }
        return insets.getSystemWindowInsetRight();
    }

    private int getBottomInset(WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            int navigation = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
            int ime = insets.getInsets(WindowInsets.Type.ime()).bottom;
            return Math.max(dp(8), Math.max(navigation, ime));
        }
        return Math.max(dp(8), insets.getSystemWindowInsetBottom());
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private class LineNumberView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final EditText target;
        private int textSize;

        LineNumberView(Context context, EditText target) {
            super(context);
            this.target = target;
            setTextSizeSp(Math.max(10, textSizeSp - 3));
            paint.setColor(Color.rgb(150, 150, 150));
            paint.setTypeface(Typeface.MONOSPACE);
            paint.setTextAlign(Paint.Align.RIGHT);
            setBackgroundColor(Color.WHITE);
        }

        void setTextSizeSp(int sp) {
            textSize = sp;
            paint.setTextSize(sp * getResources().getDisplayMetrics().scaledDensity);
            refresh();
        }

        void setTypeface(Typeface typeface) {
            paint.setTypeface(typeface);
            refresh();
        }

        void refresh() {
            if (isInLayout()) {
                post(this::requestLayout);
            } else {
                requestLayout();
            }
            invalidate();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int maxLine = Math.max(1, countLines(target.getText().toString()));
            int digits = String.valueOf(maxLine).length();
            int width = dp(14) + (int) Math.ceil(paint.measureText(repeat('9', digits)));
            int height = resolveSize(Math.max(target.getMeasuredHeight(), getSuggestedMinimumHeight()), heightMeasureSpec);
            setMeasuredDimension(width, height);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            Layout layout = target.getLayout();
            if (layout == null) {
                return;
            }
            CharSequence text = target.getText();
            int logicalLine = 1;
            int x = getWidth() - dp(6);
            int topPadding = target.getTotalPaddingTop();
            int scrollY = target.getScrollY();
            int viewBottom = getHeight();
            for (int visualLine = 0; visualLine < layout.getLineCount(); visualLine++) {
                int start = layout.getLineStart(visualLine);
                if (start == 0 || text.charAt(start - 1) == '\n') {
                    int baseline = topPadding + layout.getLineBaseline(visualLine) - scrollY;
                    if (baseline < 0) {
                        logicalLine++;
                        continue;
                    }
                    if (baseline > viewBottom) {
                        break;
                    }
                    canvas.drawText(String.valueOf(logicalLine), x, baseline, paint);
                    logicalLine++;
                }
            }
        }
    }

    private class ScrollIndicatorView extends View {
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final EditText target;

        ScrollIndicatorView(Context context, EditText target) {
            super(context);
            this.target = target;
            trackPaint.setColor(Color.rgb(232, 232, 232));
            thumbPaint.setColor(Color.rgb(120, 120, 120));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int height = getHeight();
            int width = getWidth();
            if (height <= 0 || width <= 0) {
                return;
            }
            int range = getEditorScrollRange();
            int viewport = target.getHeight();
            if (range <= viewport || viewport <= 0) {
                return;
            }

            int scrollY = Math.max(0, target.getScrollY());
            int maxScroll = Math.max(1, range - viewport);
            int thumbHeight = Math.max(dp(28), height * viewport / range);
            int maxTop = Math.max(0, height - thumbHeight);
            int thumbTop = Math.min(maxTop, maxTop * scrollY / maxScroll);
            canvas.drawRect(width - dp(1), 0, width, height, trackPaint);
            canvas.drawRoundRect(
                    0,
                    thumbTop,
                    width,
                    thumbTop + thumbHeight,
                    dp(2),
                    dp(2),
                    thumbPaint);
        }

        private int getEditorScrollRange() {
            Layout layout = target.getLayout();
            if (layout == null) {
                return target.getHeight();
            }
            return layout.getHeight() + target.getTotalPaddingTop() + target.getTotalPaddingBottom();
        }
    }

    private class EditorTouchLayer extends View {
        private final SelectionEditText target;
        private final int touchSlop;
        private final int minFlingVelocity;
        private final int maxFlingVelocity;
        private final OverScroller scroller;
        private MotionEvent downEvent;
        private VelocityTracker velocityTracker;
        private float downX;
        private float downY;
        private float lastY;
        private boolean dragging;

        EditorTouchLayer(Context context, SelectionEditText target) {
            super(context);
            this.target = target;
            ViewConfiguration config = ViewConfiguration.get(context);
            touchSlop = config.getScaledTouchSlop();
            minFlingVelocity = config.getScaledMinimumFlingVelocity();
            maxFlingVelocity = config.getScaledMaximumFlingVelocity();
            scroller = new OverScroller(context);
            setBackgroundColor(Color.TRANSPARENT);
            setClickable(true);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    scroller.abortAnimation();
                    recycleDownEvent();
                    downEvent = MotionEvent.obtain(event);
                    downX = event.getX();
                    downY = event.getY();
                    lastY = downY;
                    dragging = false;
                    startVelocityTracking(event);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    addVelocityMovement(event);
                    float totalY = event.getY() - downY;
                    float totalX = event.getX() - downX;
                    if (!dragging
                            && Math.abs(totalY) > touchSlop
                            && Math.abs(totalY) > Math.abs(totalX)) {
                        dragging = true;
                        target.clearFocus();
                        hideKeyboard();
                    }
                    if (dragging) {
                        int deltaY = Math.round(lastY - event.getY());
                        scrollTargetBy(deltaY);
                        lastY = event.getY();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    addVelocityMovement(event);
                    if (dragging) {
                        flingTarget();
                    } else {
                        target.handleTapFromOverlay(downEvent, event);
                    }
                    dragging = false;
                    recycleDownEvent();
                    recycleVelocityTracker();
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    recycleDownEvent();
                    recycleVelocityTracker();
                    return true;
                default:
                    return true;
            }
        }

        @Override
        public void computeScroll() {
            if (scroller.computeScrollOffset()) {
                target.scrollTo(target.getScrollX(), clampTargetScrollY(scroller.getCurrY()));
                postInvalidateOnAnimation();
            }
        }

        private void scrollTargetBy(int deltaY) {
            target.scrollTo(target.getScrollX(), clampTargetScrollY(target.getScrollY() + deltaY));
        }

        private void flingTarget() {
            if (velocityTracker == null) {
                return;
            }
            int maxScroll = getTargetMaxScrollY();
            if (maxScroll <= 0) {
                return;
            }
            velocityTracker.computeCurrentVelocity(1000, maxFlingVelocity);
            int velocityY = Math.round(-velocityTracker.getYVelocity());
            if (Math.abs(velocityY) < minFlingVelocity) {
                return;
            }
            scroller.fling(target.getScrollX(), target.getScrollY(), 0, velocityY,
                    0, 0, 0, maxScroll);
            postInvalidateOnAnimation();
        }

        private int clampTargetScrollY(int scrollY) {
            return Math.max(0, Math.min(scrollY, getTargetMaxScrollY()));
        }

        private int getTargetMaxScrollY() {
            Layout layout = target.getLayout();
            if (layout == null) {
                return 0;
            }
            int contentHeight = layout.getHeight()
                    + target.getTotalPaddingTop()
                    + target.getTotalPaddingBottom();
            return Math.max(0, contentHeight - target.getHeight());
        }

        private void hideKeyboard() {
            InputMethodManager imm = (InputMethodManager) getContext()
                    .getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(target.getWindowToken(), 0);
            }
        }

        private void startVelocityTracking(MotionEvent event) {
            recycleVelocityTracker();
            velocityTracker = VelocityTracker.obtain();
            velocityTracker.addMovement(event);
        }

        private void addVelocityMovement(MotionEvent event) {
            if (velocityTracker != null) {
                velocityTracker.addMovement(event);
            }
        }

        private void recycleVelocityTracker() {
            if (velocityTracker != null) {
                velocityTracker.recycle();
                velocityTracker = null;
            }
        }

        private void recycleDownEvent() {
            if (downEvent != null) {
                downEvent.recycle();
                downEvent = null;
            }
        }
    }

    private String repeat(char value, int count) {
        StringBuilder builder = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            builder.append(value);
        }
        return builder.toString();
    }

    private static class OpenDocument {
        Uri uri;
        String title;
        String text;
        boolean dirty;

        OpenDocument(Uri uri, String title, String text, boolean dirty) {
            this.uri = uri;
            this.title = title;
            this.text = text;
            this.dirty = dirty;
        }
    }

    private static class SelectionEditText extends EditText {
        private SelectionListener selectionListener;
        private ScrollListener scrollListener;
        private float downTouchX;
        private float downTouchY;
        private float lastTouchY;
        private MotionEvent downEvent;
        private VelocityTracker velocityTracker;
        private boolean draggingScroll;
        private final int touchSlop;
        private final int minFlingVelocity;
        private final int maxFlingVelocity;
        private final OverScroller scroller;

        SelectionEditText(Context context) {
            super(context);
            ViewConfiguration config = ViewConfiguration.get(context);
            touchSlop = config.getScaledTouchSlop();
            minFlingVelocity = config.getScaledMinimumFlingVelocity();
            maxFlingVelocity = config.getScaledMaximumFlingVelocity();
            scroller = new OverScroller(context);
        }

        void setSelectionListener(SelectionListener selectionListener) {
            this.selectionListener = selectionListener;
        }

        void setScrollListener(ScrollListener scrollListener) {
            this.scrollListener = scrollListener;
        }

        @Override
        protected void onSelectionChanged(int selStart, int selEnd) {
            super.onSelectionChanged(selStart, selEnd);
            if (selectionListener != null) {
                selectionListener.onSelectionChanged(selStart, selEnd);
            }
        }

        @Override
        protected void onScrollChanged(int horiz, int vert, int oldHoriz, int oldVert) {
            super.onScrollChanged(horiz, vert, oldHoriz, oldVert);
            if (scrollListener != null) {
                scrollListener.onScrollChanged();
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (downEvent != null) {
                        downEvent.recycle();
                    }
                    downEvent = MotionEvent.obtain(event);
                    downTouchX = event.getX();
                    downTouchY = event.getY();
                    lastTouchY = event.getY();
                    draggingScroll = false;
                    scroller.abortAnimation();
                    startVelocityTracking(event);
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    return true;
                case MotionEvent.ACTION_MOVE:
                    addVelocityMovement(event);
                    float currentY = event.getY();
                    float totalY = currentY - downTouchY;
                    float totalX = event.getX() - downTouchX;
                    int deltaY = Math.round(lastTouchY - currentY);
                    if (!draggingScroll
                            && Math.abs(totalY) > touchSlop
                            && Math.abs(totalY) > Math.abs(totalX)) {
                        draggingScroll = true;
                        clearFocus();
                        hideKeyboardForScroll();
                    }
                    if (draggingScroll && canScrollVertically()) {
                        scrollTo(getScrollX(), clampScrollY(getScrollY() + deltaY));
                        lastTouchY = currentY;
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    addVelocityMovement(event);
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(false);
                    }
                    if (!draggingScroll) {
                        handleTap(event);
                    } else {
                        flingFromTouch();
                    }
                    draggingScroll = false;
                    recycleDownEvent();
                    recycleVelocityTracker();
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(false);
                    }
                    draggingScroll = false;
                    recycleDownEvent();
                    recycleVelocityTracker();
                    return true;
                default:
                    break;
            }
            return super.onTouchEvent(event);
        }

        @Override
        public void computeScroll() {
            if (scroller.computeScrollOffset()) {
                scrollTo(getScrollX(), clampScrollY(scroller.getCurrY()));
                postInvalidateOnAnimation();
            }
        }

        @Override
        public boolean performClick() {
            return super.performClick();
        }

        private void handleTap(MotionEvent upEvent) {
            performClick();
            if (downEvent != null) {
                super.onTouchEvent(downEvent);
            }
            super.onTouchEvent(upEvent);
        }

        void handleTapFromOverlay(MotionEvent downEvent, MotionEvent upEvent) {
            performClick();
            if (downEvent != null) {
                super.onTouchEvent(downEvent);
            }
            super.onTouchEvent(upEvent);
        }

        private void hideKeyboardForScroll() {
            InputMethodManager imm = (InputMethodManager) getContext()
                    .getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(getWindowToken(), 0);
            }
        }

        private void recycleDownEvent() {
            if (downEvent != null) {
                downEvent.recycle();
                downEvent = null;
            }
        }

        private void startVelocityTracking(MotionEvent event) {
            recycleVelocityTracker();
            velocityTracker = VelocityTracker.obtain();
            velocityTracker.addMovement(event);
        }

        private void addVelocityMovement(MotionEvent event) {
            if (velocityTracker != null) {
                velocityTracker.addMovement(event);
            }
        }

        private void flingFromTouch() {
            if (velocityTracker == null || !canScrollVertically()) {
                return;
            }
            velocityTracker.computeCurrentVelocity(1000, maxFlingVelocity);
            int velocityY = Math.round(-velocityTracker.getYVelocity());
            if (Math.abs(velocityY) < minFlingVelocity) {
                return;
            }
            Layout layout = getLayout();
            if (layout == null) {
                return;
            }
            scroller.fling(
                    getScrollX(),
                    getScrollY(),
                    0,
                    velocityY,
                    0,
                    0,
                    0,
                    getMaxScrollY(layout));
            postInvalidateOnAnimation();
        }

        private void recycleVelocityTracker() {
            if (velocityTracker != null) {
                velocityTracker.recycle();
                velocityTracker = null;
            }
        }

        private boolean canScrollVertically() {
            Layout layout = getLayout();
            return layout != null && getMaxScrollY(layout) > 0;
        }

        private int clampScrollY(int scrollY) {
            Layout layout = getLayout();
            if (layout == null) {
                return 0;
            }
            return Math.max(0, Math.min(scrollY, getMaxScrollY(layout)));
        }

        private int getMaxScrollY(Layout layout) {
            int contentHeight = layout.getHeight() + getTotalPaddingTop() + getTotalPaddingBottom();
            return Math.max(0, contentHeight - getHeight());
        }
    }

    private interface SelectionListener {
        void onSelectionChanged(int selStart, int selEnd);
    }

    private interface ScrollListener {
        void onScrollChanged();
    }
}
