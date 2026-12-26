package com.siproxygo.ui;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import com.siproxygo.Conversations;

public class ConversationActivity extends AppCompatActivity {

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final boolean hasAccounts =
                !Conversations.getInstance(this).getAccounts().isEmpty();
        final Intent intent =
                new Intent(this, hasAccounts ? ConversationsActivity.class : WelcomeActivity.class);
        intent.putExtra("init", true);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        new Handler(Looper.getMainLooper()).post(this::finish);
    }
}
