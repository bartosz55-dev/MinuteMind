package com.antigravity.geminiwear;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.database.SQLException;
import android.text.format.DateFormat;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Date;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

final class ChatHistoryDialog extends Dialog {
    private final ChatHistory history;
    private final LongConsumer onDeleted;
    private final Consumer<ChatHistory.Conversation> onOpen;
    private final LinearLayout rows;

    ChatHistoryDialog(Context context, ChatHistory history, Runnable newChat,
                      Consumer<ChatHistory.Conversation> open, LongConsumer deleted) {
        super(context, R.style.AppTheme);
        this.history = history;
        onDeleted = deleted;
        onOpen = open;
        setContentView(R.layout.dialog_chat_history);
        getWindow().setBackgroundDrawable(WatchTheme.load(context).backdrop(context));
        rows = findViewById(R.id.historyRows);
        findViewById(R.id.startNewChat).setOnClickListener(v -> {
            dismiss();
            newChat.run();
        });
        refresh();
    }

    private void refresh() {
        rows.removeViews(2, rows.getChildCount() - 2);
        List<ChatHistory.Conversation> chats = history.conversations();
        if (chats.isEmpty()) {
            TextView empty = new TextView(getContext());
            empty.setText("Brak zapisanych rozmów");
            empty.setGravity(android.view.Gravity.CENTER);
            rows.addView(empty);
            return;
        }
        for (ChatHistory.Conversation chat : chats) {
            View row = getLayoutInflater().inflate(R.layout.item_model_option, rows, false);
            ((TextView) row.findViewById(R.id.tvModelTitle)).setText(chat.title());
            String date = DateFormat.getDateFormat(getContext()).format(new Date(chat.updated()));
            ((TextView) row.findViewById(R.id.tvModelSubtitle)).setText(chat.provider().label + " · " + date);
            row.setOnClickListener(v -> new AlertDialog.Builder(getContext())
                    .setTitle(chat.title())
                    .setItems(new String[]{"Otwórz rozmowę", "Usuń rozmowę"}, (dialog, index) -> {
                        if (index == 0) {
                            dismiss();
                            onOpen.accept(chat);
                        } else confirmDelete(chat.id());
                    }).show());
            rows.addView(row);
        }
        View deleteAll = getLayoutInflater().inflate(R.layout.item_delete_history, rows, false);
        deleteAll.setOnClickListener(v -> confirmDelete(0));
        rows.addView(deleteAll);
    }

    private void confirmDelete(long id) {
        new AlertDialog.Builder(getContext())
                .setMessage(id == 0 ? "Usunąć wszystkie zapisane rozmowy?" : "Usunąć tę rozmowę?")
                .setNegativeButton("Anuluj", null)
                .setPositiveButton("Usuń", (dialog, which) -> {
                    try {
                        history.delete(id);
                        onDeleted.accept(id);
                        refresh();
                    } catch (SQLException e) {
                        Toast.makeText(getContext(), "Nie udało się usunąć historii.", Toast.LENGTH_SHORT).show();
                    }
                }).show();
    }

    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
        return ViewMotionHelper.scrollWithCrown(findViewById(R.id.historyScroll), event)
                || super.dispatchGenericMotionEvent(event);
    }
}
