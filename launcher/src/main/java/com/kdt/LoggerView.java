package com.kdt;

import android.content.Context;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.util.Log;
import android.view.View;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.ToggleButton;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.constraintlayout.widget.ConstraintLayout;

import git.artdeell.mojo.Logger;
import git.artdeell.mojo.R;
import git.artdeell.mojo.Tools;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Displays the existing launcher/game log and keeps showing new log events.
 */
public class LoggerView extends ConstraintLayout {
    private static final String TAG = "GlyvorLoggerView";
    private static final int MAX_HISTORY_BYTES = 1024 * 1024;

    private final Object mLogLock = new Object();
    private final List<String> mPendingLogEvents = new ArrayList<>();

    private Logger.eventLogListener mLogListener;
    private ToggleButton mLogToggle;
    private DefocusableScrollView mScrollView;
    private TextView mLogTextView;

    private boolean mIsLoggingEnabled;
    private boolean mIsLoadingHistory;
    private int mLogSessionId;

    public LoggerView(@NonNull Context context) {
        this(context, null);
    }

    public LoggerView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    @Override
    public void setVisibility(int visibility) {
        super.setVisibility(visibility);
        // The log capture is enabled whenever the log panel is shown.
        if (mLogToggle != null) {
            mLogToggle.setChecked(visibility == VISIBLE);
        }
    }

    private void init() {
        inflate(getContext(), R.layout.view_logger, this);

        mLogTextView = findViewById(R.id.content_log_view);
        mLogTextView.setTypeface(Typeface.MONOSPACE);
        mLogTextView.setMaxLines(Integer.MAX_VALUE);
        mLogTextView.setEllipsize(null);
        mLogTextView.setVisibility(GONE);

        mScrollView = findViewById(R.id.content_log_scroll);
        mScrollView.setKeepFocusing(true);

        mLogListener = text -> {
            final int session;
            synchronized (mLogLock) {
                if (!mIsLoggingEnabled) return;

                // Buffer events while the saved history is being loaded. This
                // prevents live output from being overwritten by the history.
                if (mIsLoadingHistory) {
                    mPendingLogEvents.add(text);
                    return;
                }
                session = mLogSessionId;
            }

            post(() -> {
                synchronized (mLogLock) {
                    if (!mIsLoggingEnabled || session != mLogSessionId) return;
                }
                appendLogText(text);
            });
        };

        mLogToggle = findViewById(R.id.content_log_toggle_log);
        mLogToggle.setOnCheckedChangeListener((button, isChecked) -> {
            mLogTextView.setVisibility(isChecked ? VISIBLE : GONE);
            if (isChecked) {
                startLogCapture();
            } else {
                stopLogCapture(true);
            }
        });
        mLogToggle.setChecked(false);

        ImageButton cancelButton = findViewById(R.id.log_view_cancel);
        cancelButton.setOnClickListener(view -> LoggerView.this.setVisibility(GONE));

        ToggleButton autoscrollToggle = findViewById(R.id.content_log_toggle_autoscroll);
        autoscrollToggle.setOnCheckedChangeListener((button, isChecked) -> {
            if (isChecked) mScrollView.fullScroll(View.FOCUS_DOWN);
            mScrollView.setKeepFocusing(isChecked);
        });
        autoscrollToggle.setChecked(true);
    }

    private void startLogCapture() {
        final int session;
        synchronized (mLogLock) {
            mLogSessionId++;
            session = mLogSessionId;
            mIsLoggingEnabled = true;
            mIsLoadingHistory = true;
            mPendingLogEvents.clear();
        }

        mLogTextView.setText("");
        // Subscribe before reading the file so output produced during history
        // loading is buffered and can be appended after the saved history.
        Logger.setLogListener(mLogListener);

        Thread historyLoader = new Thread(() -> {
            String history = readRecentLogHistory();

            post(() -> {
                final List<String> pendingEvents;
                synchronized (mLogLock) {
                    if (!mIsLoggingEnabled || session != mLogSessionId) return;
                    pendingEvents = new ArrayList<>(mPendingLogEvents);
                    mPendingLogEvents.clear();
                    mIsLoadingHistory = false;
                }

                StringBuilder output = new StringBuilder(history);
                int alreadyInHistory = findPendingPrefixAtHistoryEnd(history, pendingEvents);
                for (int i = alreadyInHistory; i < pendingEvents.size(); i++) {
                    output.append(pendingEvents.get(i)).append('\n');
                }

                mLogTextView.setText(output);
                scrollToLatest();
            });
        }, "Glyvor-Log-History");
        historyLoader.setDaemon(true);
        historyLoader.start();
    }

    private void stopLogCapture(boolean clearOutput) {
        synchronized (mLogLock) {
            mLogSessionId++;
            mIsLoggingEnabled = false;
            mIsLoadingHistory = false;
            mPendingLogEvents.clear();
        }
        Logger.setLogListener(null);

        if (clearOutput && mLogTextView != null) {
            mLogTextView.setText("");
        }
    }

    /**
     * Reads the latest part of latestlog.txt. A limit prevents a very large log
     * from causing excessive memory use when the viewer is opened.
     */
    private String readRecentLogHistory() {
        File logFile = new File(Tools.DIR_GAME_HOME, "latestlog.txt");
        if (!logFile.isFile()) return "";

        try (RandomAccessFile input = new RandomAccessFile(logFile, "r")) {
            long fileLength = input.length();
            long start = Math.max(0L, fileLength - MAX_HISTORY_BYTES);
            int byteCount = (int) (fileLength - start);
            byte[] data = new byte[byteCount];

            input.seek(start);
            input.readFully(data);

            int offset = 0;
            if (start > 0) {
                // Drop the first partial line when the file was truncated to
                // the history limit.
                while (offset < data.length && data[offset] != '\n') {
                    offset++;
                }
                if (offset < data.length) offset++;
            }

            return new String(data, offset, data.length - offset, StandardCharsets.UTF_8);
        } catch (IOException exception) {
            Log.w(TAG, "Could not read latestlog.txt", exception);
            return "";
        }
    }

    /**
     * If the listener events were also written before the file snapshot was
     * read, their concatenated prefix already exists at the end of the history.
     * Skip that prefix to avoid displaying the same latest lines twice.
     */
    private static int findPendingPrefixAtHistoryEnd(String history, List<String> events) {
        for (int count = events.size(); count > 0; count--) {
            StringBuilder candidate = new StringBuilder();
            for (int i = 0; i < count; i++) {
                candidate.append(events.get(i)).append('\n');
            }
            if (history.endsWith(candidate.toString())) return count;
        }
        return 0;
    }

    private void appendLogText(String text) {
        mLogTextView.append(text);
        mLogTextView.append("\n");
        scrollToLatest();
    }

    private void scrollToLatest() {
        if (mScrollView != null && mScrollView.isKeepFocusing()) {
            mScrollView.post(() -> mScrollView.fullScroll(View.FOCUS_DOWN));
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        stopLogCapture(false);
        super.onDetachedFromWindow();
    }
}
