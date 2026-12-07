package com.antigravity.geminiwear;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

final class ChatHistory extends SQLiteOpenHelper {
    record Conversation(long id, AiProvider provider, String endpoint, String title, long updated) {}

    ChatHistory(Context context) {
        super(context, "chat_history.db", null, 1);
    }

    @Override public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE chats (id INTEGER PRIMARY KEY AUTOINCREMENT, provider TEXT NOT NULL,"
                + " endpoint TEXT NOT NULL, title TEXT NOT NULL, updated INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE messages (id INTEGER PRIMARY KEY, chat INTEGER NOT NULL REFERENCES chats(id)"
                + " ON DELETE CASCADE, role TEXT NOT NULL, body TEXT NOT NULL, photo TEXT)");
        db.execSQL("CREATE INDEX messages_by_chat ON messages(chat)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        throw new IllegalStateException("Unsupported chat history version");
    }

    long saveTurn(long id, AiProvider provider, String endpoint, ChatMessage question, ChatMessage answer) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues row = new ContentValues();
            row.put("updated", System.currentTimeMillis());
            if (id == 0) {
                String title = question.hasImage() && question.getText().trim().isEmpty()
                        ? "Rozmowa ze zdjęciem" : question.getText().trim().replaceAll("\\s+", " ");
                int end = title.offsetByCodePoints(0, Math.min(80, title.codePointCount(0, title.length())));
                row.put("title", title.substring(0, end) + (end < title.length() ? "…" : ""));
                row.put("provider", provider.name());
                row.put("endpoint", endpoint);
                id = db.insertOrThrow("chats", null, row);
            } else {
                db.update("chats", row, "id=?", args(id));
            }
            insert(db, id, question);
            insert(db, id, answer);
            db.setTransactionSuccessful();
            return id;
        } finally {
            db.endTransaction();
        }
    }

    private void insert(SQLiteDatabase db, long id, ChatMessage message) {
        ContentValues row = new ContentValues();
        row.put("chat", id);
        row.put("role", message.getRole());
        row.put("body", message.getText());
        row.put("photo", message.getBase64Image());
        db.insertOrThrow("messages", null, row);
    }

    List<Conversation> conversations() {
        List<Conversation> result = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT id,provider,endpoint,title,updated FROM chats ORDER BY updated DESC,id DESC", null)) {
            while (cursor.moveToNext()) {
                result.add(new Conversation(cursor.getLong(0), AiProvider.valueOf(cursor.getString(1)),
                        cursor.getString(2), cursor.getString(3), cursor.getLong(4)));
            }
        }
        return result;
    }

    List<ChatMessage> messages(long id) {
        List<ChatMessage> result = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT role,body,photo FROM messages WHERE chat=? ORDER BY id", args(id))) {
            while (cursor.moveToNext()) {
                result.add(new ChatMessage(cursor.getString(0), cursor.getString(1), cursor.getString(2)));
            }
        }
        return result;
    }

    void delete(long id) {
        getWritableDatabase().delete("chats", id == 0 ? null : "id=?", id == 0 ? null : args(id));
    }

    private static String[] args(long id) {
        return new String[]{Long.toString(id)};
    }
}
