package com.ez.zalopatch;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Lifecycle;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.io.IOException;
import java.text.DateFormat;
import java.util.List;
import java.util.Locale;

public final class CallRecordingsActivity {
    private CallRecordingsActivity() {
    }

    public static final class RecordingsFragment extends Fragment {
        private RecordingsAdapter adapter;
        private TextView empty;
        private TextView storage;
        private boolean loading;
        private final Handler handler = new Handler(Looper.getMainLooper());
        private final Runnable retryPoll = () -> {
            if (loading) handler.postDelayed(this.retryPoll, RetryWatch.FIRST_DELAY_MS);
            else refreshAsync();
        };
        @Nullable private File retryFile;
        private long retryStartedAt;
        private long retryDelayMs;

        @Nullable
        @Override
        public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                @Nullable Bundle savedInstanceState) {
            return inflater.inflate(R.layout.fragment_call_recordings, container, false);
        }

        @Override
        public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
            super.onViewCreated(view, savedInstanceState);
            // Slide the page as one surface, not row by row.
            if (view instanceof android.view.ViewGroup) {
                ((android.view.ViewGroup) view).setTransitionGroup(true);
            }
            empty = view.findViewById(R.id.zp_recordings_empty);
            storage = view.findViewById(R.id.zp_recordings_storage);
            RecyclerView list = view.findViewById(R.id.zp_recordings_list);
            list.setLayoutManager(new LinearLayoutManager(requireContext()));
            if (requireActivity() instanceof ZpSettingsActivity) {
                ((ZpSettingsActivity) requireActivity()).reserveApplyBarSpace(list);
            }
            adapter = new RecordingsAdapter(new RecordingsAdapter.Listener() {
                @Override
                public void onClick(CallRecordingStore.Entry entry) {
                    if (entry.raw()) {
                        retryConversion(entry);
                    } else {
                        openRecording(entry);
                    }
                }

                @Override
                public void onLongClick(CallRecordingStore.Entry entry) {
                    confirmDelete(entry);
                }
            });
            list.setAdapter(adapter);
            refreshAsync();
        }

        @Override
        public void onResume() {
            super.onResume();
            refreshAsync();
        }

        @Override
        public void onStop() {
            handler.removeCallbacks(retryPoll);
            super.onStop();
        }

        @Override
        public void onDestroy() {
            handler.removeCallbacks(retryPoll);
            retryFile = null;
            super.onDestroy();
        }

        private void refreshAsync() {
            if (loading || !isAdded()) return;
            loading = true;
            android.content.Context context = targetContext().getApplicationContext();
            File watched = retryFile;
            new Thread(() -> {
                CallRecordingStore.recover(context);
                List<CallRecordingStore.Entry> entries = CallRecordingStore.list(context);
                long totalSize = 0L;
                java.util.Set<String> converting = new java.util.HashSet<>();
                for (CallRecordingStore.Entry entry : entries) {
                    totalSize += entry.size();
                    if (entry.raw() && entry.rawFile() != null && RetryWatch.processing(entry.rawFile())) {
                        converting.add(entry.rawFile().getAbsolutePath());
                    }
                }
                long finalTotalSize = totalSize;
                boolean processing = RetryWatch.processing(watched);
                handler.post(() -> {
                    loading = false;
                    if (!isAdded()) return;
                    if (watched != null && watched == retryFile) continueRetryWatch(processing);
                    if (retryFile != null && processing) converting.add(retryFile.getAbsolutePath());
                    adapter.setConvertingPaths(converting);
                    adapter.submitList(entries);
                    empty.setVisibility(entries.isEmpty() ? View.VISIBLE : View.GONE);
                    storage.setText(getString(R.string.zp_call_recordings_storage,
                            entries.size(), formatBytes(finalTotalSize)));
                });
            }, "call-recordings-load").start();
        }

        private void openRecording(CallRecordingStore.Entry entry) {
            Intent intent = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(entry.uri(), "audio/mp4")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                startActivity(intent);
            } catch (ActivityNotFoundException exception) {
                Toast.makeText(requireContext(), R.string.zp_call_recording_open_failed,
                        Toast.LENGTH_SHORT).show();
            }
        }

        private void retryConversion(CallRecordingStore.Entry entry) {
            android.content.Context context = targetContext().getApplicationContext();
            new Thread(() -> {
                CallRecordingStore.RetryResult result = CallRecordingStore.retry(context, entry);
                handler.post(() -> {
                    if (!isAdded()) return;
                    int message = switch (result) {
                        case QUEUED -> R.string.zp_call_recording_retry_queued;
                        case ALREADY_QUEUED -> R.string.zp_call_recording_retry_busy;
                        case INVALID_AUDIO -> R.string.zp_call_recording_retry_invalid;
                        case UNAVAILABLE -> R.string.zp_call_recording_retry_failed;
                    };
                    Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
                    if (result == CallRecordingStore.RetryResult.QUEUED) {
                        retryFile = entry.rawFile();
                        retryStartedAt = SystemClock.uptimeMillis();
                        retryDelayMs = 0L;
                        if (entry.rawFile() != null) adapter.markConverting(entry.rawFile().getAbsolutePath());
                        continueRetryWatch(true);
                    }
                });
            }, "call-recording-retry").start();
        }

        /** Refreshes until the retried conversion settles, while the page is visible. */
        private void continueRetryWatch(boolean processing) {
            handler.removeCallbacks(retryPoll);
            long delay = RetryWatch.nextDelay(retryDelayMs,
                    SystemClock.uptimeMillis() - retryStartedAt, processing);
            if (delay < 0L) {
                retryFile = null;
            } else if (getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)) {
                retryDelayMs = delay;
                handler.postDelayed(retryPoll, delay);
            }
        }

        private void confirmDelete(CallRecordingStore.Entry entry) {
            MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(entry.raw()
                            ? R.string.zp_call_recording_delete_raw_title
                            : R.string.zp_call_recording_delete_title)
                    .setNegativeButton(R.string.zp_cancel, null)
                    .setPositiveButton(R.string.zp_delete, (dialog, which) -> {
                        if (!CallRecordingStore.delete(targetContext(), entry)) {
                            Toast.makeText(requireContext(),
                                    R.string.zp_call_recording_delete_failed,
                                    Toast.LENGTH_SHORT).show();
                            return;
                        }
                        refreshAsync();
                    });
            if (!entry.raw()) {
                builder.setMessage(R.string.zp_call_recording_delete_message);
            }
            builder.show();
        }

        private android.content.Context targetContext() {
            return ((SettingsHost) requireActivity()).settingsContext();
        }
    }

    /** Poll schedule for a retried conversion: back off while pending, stop once it settles. */
    static final class RetryWatch {
        static final long FIRST_DELAY_MS = 1_000L;
        static final long MAX_DELAY_MS = 5_000L;
        static final long DEADLINE_MS = 5 * 60_000L;

        private RetryWatch() {
        }

        static long nextDelay(long previousMs, long elapsedMs, boolean processing) {
            if (!processing || elapsedMs >= DEADLINE_MS) return -1L;
            return previousMs <= 0L ? FIRST_DELAY_MS : Math.min(previousMs * 2, MAX_DELAY_MS);
        }

        static boolean processing(@Nullable File raw) {
            if (raw == null || !raw.isFile()) return false;
            try {
                CallRecordingFinalization.Next next = CallRecordingFinalization.read(raw).next();
                return next == CallRecordingFinalization.Next.CONVERT
                        || next == CallRecordingFinalization.Next.VERIFY_PUBLICATION;
            } catch (IOException unreadable) {
                return false;
            }
        }
    }

    private static final class RecordingsAdapter extends
            ListAdapter<CallRecordingStore.Entry, RecordingsAdapter.Holder> {
        interface Listener {
            void onClick(CallRecordingStore.Entry entry);

            void onLongClick(CallRecordingStore.Entry entry);
        }

        private static final DiffUtil.ItemCallback<CallRecordingStore.Entry> DIFF =
                new DiffUtil.ItemCallback<CallRecordingStore.Entry>() {
                    @Override
                    public boolean areItemsTheSame(@NonNull CallRecordingStore.Entry oldItem,
                            @NonNull CallRecordingStore.Entry newItem) {
                        return oldItem.uri().equals(newItem.uri());
                    }

                    @Override
                    public boolean areContentsTheSame(@NonNull CallRecordingStore.Entry oldItem,
                            @NonNull CallRecordingStore.Entry newItem) {
                        return oldItem.size() == newItem.size()
                                && oldItem.durationMs() == newItem.durationMs()
                                && oldItem.startedAt() == newItem.startedAt()
                                && oldItem.name().equals(newItem.name());
                    }
                };
        private final Listener listener;
        private java.util.Set<String> convertingPaths = java.util.Collections.emptySet();

        RecordingsAdapter(Listener listener) {
            super(DIFF);
            this.listener = listener;
        }

        void setConvertingPaths(java.util.Set<String> paths) {
            if (!convertingPaths.equals(paths)) {
                convertingPaths = new java.util.HashSet<>(paths);
                notifyDataSetChanged();
            }
        }

        void markConverting(String path) {
            if (convertingPaths.contains(path)) return;
            java.util.Set<String> next = new java.util.HashSet<>(convertingPaths);
            next.add(path);
            convertingPaths = next;
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_call_recording, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            CallRecordingStore.Entry entry = getItem(position);
            boolean converting = entry.raw() && entry.rawFile() != null
                    && convertingPaths.contains(entry.rawFile().getAbsolutePath());
            holder.title.setText(entry.name());
            holder.summary.setText(entrySummary(holder.itemView, entry, converting));
            holder.progress.setVisibility(converting ? View.VISIBLE : View.GONE);
            holder.action.setVisibility(converting ? View.GONE : View.VISIBLE);
            if (!converting) {
                holder.action.setImageResource(entry.raw() ? R.drawable.ic_zp_refresh_cw : R.drawable.ic_zp_play);
                holder.action.setContentDescription(holder.itemView.getContext().getString(
                        entry.raw() ? R.string.zp_call_recording_retry_action : R.string.zp_call_recording_play_action));
                holder.action.setOnClickListener(clicked -> listener.onClick(entry));
            } else {
                holder.action.setOnClickListener(null);
            }
            holder.delete.setOnClickListener(clicked -> listener.onLongClick(entry));
            holder.itemView.setOnClickListener(converting ? null : clicked -> listener.onClick(entry));
            holder.itemView.setOnLongClickListener(clicked -> {
                listener.onLongClick(entry);
                return true;
            });
        }

        static final class Holder extends RecyclerView.ViewHolder {
            final TextView title;
            final TextView summary;
            final View progress;
            final android.widget.ImageButton action;
            final android.widget.ImageButton delete;

            Holder(View itemView) {
                super(itemView);
                title = itemView.findViewById(R.id.zp_list_title);
                summary = itemView.findViewById(R.id.zp_list_summary);
                progress = itemView.findViewById(R.id.zp_recording_progress);
                action = itemView.findViewById(R.id.zp_recording_action);
                delete = itemView.findViewById(R.id.zp_recording_delete);
            }
        }
    }

    private static String entrySummary(View view, CallRecordingStore.Entry entry, boolean converting) {
        String date = RelativeTime.dateTime(
                view.getContext().getResources(), entry.startedAt(),
                DateFormat.MEDIUM, DateFormat.SHORT);
        if (converting) {
            return view.getContext().getString(
                    R.string.zp_call_recording_converting_summary, formatBytes(entry.size()));
        }
        if (entry.raw()) {
            return view.getContext().getString(R.string.zp_call_recording_raw_summary,
                    date, formatBytes(entry.size()));
        }
        return date + " · " + formatDuration(entry.durationMs()) + " · "
                + formatBytes(entry.size());
    }

    static String formatDuration(long durationMs) {
        long seconds = Math.max(0L, durationMs) / 1000L;
        long hours = seconds / 3600L;
        long minutes = (seconds % 3600L) / 60L;
        long remainingSeconds = seconds % 60L;
        if (hours > 0L) {
            return String.format(Locale.US, "%d:%02d:%02d",
                    hours, minutes, remainingSeconds);
        }
        return String.format(Locale.US, "%d:%02d", minutes, remainingSeconds);
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024L) return bytes + " B";
        if (bytes < 1024L * 1024L) {
            return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        }
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
    }
}
