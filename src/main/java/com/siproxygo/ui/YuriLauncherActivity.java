package com.siproxygo.ui;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import androidx.appcompat.app.AppCompatActivity;
import com.siproxygo.bisat.BisatLog;

public class YuriLauncherActivity extends AppCompatActivity {

    @Override
    public void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final var intent = getIntent();
        final var data = intent == null ? null : intent.getData();
        if (data == null) {
            BisatLog.d("link_dropped", "reason", "no_data");
        } else {
            startActivity(ConversationsActivity.newChatIntent(this, data.toString(), null));
        }
        new Handler(Looper.getMainLooper()).post(this::finish);
    }
}
