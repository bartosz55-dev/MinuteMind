package com.antigravity.geminiwear;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

public class ApiKeyReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!"com.antigravity.geminiwear.SET_API_KEY".equals(intent.getAction())) return;
        String key = intent.getStringExtra("key");
        if (key == null) return;

        boolean saved = ApiKeyStore.setApiKey(context, AiProvider.GEMINI, key.trim());
        Toast.makeText(context, saved ? "Zapisano klucz Google Gemini." : "Nie udało się zapisać klucza API.",
                Toast.LENGTH_SHORT).show();
    }
}
