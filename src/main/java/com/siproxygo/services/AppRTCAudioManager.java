/*
 *  Copyright 2014 The WebRTC Project Authors. All rights reserved.
 *
 *  Use of this source code is governed by a BSD-style license
 *  that can be found in the LICENSE file in the root of the source
 *  tree. An additional intellectual property rights grant can be found
 *  in the file PATENTS.  All contributing project authors may
 *  be found in the AUTHORS file in the root of the source tree.
 */
package com.siproxygo.services;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.util.Log;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import com.google.common.collect.ImmutableSet;
import com.siproxygo.Config;
import com.siproxygo.utils.AppRTCUtils;
import com.siproxygo.xmpp.manager.JingleManager;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import org.webrtc.ThreadUtils;

public class AppRTCAudioManager {

    private final Context apprtcContext;
    private final AppRTCBluetoothManager bluetoothManager;
    @Nullable private final AudioManager audioManager;
    @Nullable private AudioManagerEvents audioManagerEvents;
    private AudioManagerState amState;
    private boolean savedIsSpeakerPhoneOn;
    private boolean savedIsMicrophoneMute;
    private boolean hasWiredHeadset;
    private CallIntegration.AudioDevice defaultAudioDevice;
    private CallIntegration.AudioDevice selectedAudioDevice;
    private CallIntegration.AudioDevice userSelectedAudioDevice;

    private Set<CallIntegration.AudioDevice> audioDevices = new HashSet<>();
    private final BroadcastReceiver wiredHeadsetReceiver;
    @Nullable private AudioManager.OnAudioFocusChangeListener audioFocusChangeListener;
    private ScheduledFuture<?> ringBackFuture;

    public AppRTCAudioManager(final Context context) {
        apprtcContext = context;
        audioManager = ((AudioManager) context.getSystemService(Context.AUDIO_SERVICE));
        bluetoothManager = AppRTCBluetoothManager.create(context, this);
        wiredHeadsetReceiver = new WiredHeadsetReceiver();
        amState = AudioManagerState.UNINITIALIZED;
        if (hasEarpiece()) {
            defaultAudioDevice = CallIntegration.AudioDevice.EARPIECE;
        } else {
            defaultAudioDevice = CallIntegration.AudioDevice.SPEAKER_PHONE;
        }
        Log.d(Config.LOGTAG, "defaultAudioDevice: " + defaultAudioDevice);
        AppRTCUtils.logDeviceInfo(Config.LOGTAG);
    }

    public void setAudioManagerEvents(final AudioManagerEvents audioManagerEvents) {
        this.audioManagerEvents = audioManagerEvents;
    }

    @SuppressWarnings("deprecation")
    public void start() {
        Log.d(Config.LOGTAG, AppRTCAudioManager.class.getName() + ".start()");
        ThreadUtils.checkIsOnMainThread();
        if (amState == AudioManagerState.RUNNING) {
            Log.e(Config.LOGTAG, "AudioManager is already active");
            return;
        }
        amState = AudioManagerState.RUNNING;
        savedIsSpeakerPhoneOn = audioManager.isSpeakerphoneOn();
        savedIsMicrophoneMute = audioManager.isMicrophoneMute();
        hasWiredHeadset = hasWiredHeadset();
        audioFocusChangeListener =
                new AudioManager.OnAudioFocusChangeListener() {
                    @Override
                    public void onAudioFocusChange(final int focusChange) {
                        final String typeOfChange =
                                switch (focusChange) {
                                    case AudioManager.AUDIOFOCUS_GAIN -> "AUDIOFOCUS_GAIN";
                                    case AudioManager.AUDIOFOCUS_GAIN_TRANSIENT ->
                                            "AUDIOFOCUS_GAIN_TRANSIENT";
                                    case AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE ->
                                            "AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE";
                                    case AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK ->
                                            "AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK";
                                    case AudioManager.AUDIOFOCUS_LOSS -> "AUDIOFOCUS_LOSS";
                                    case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ->
                                            "AUDIOFOCUS_LOSS_TRANSIENT";
                                    case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK ->
                                            "AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK";
                                    default -> "AUDIOFOCUS_INVALID";
                                };
                        Log.d(Config.LOGTAG, "onAudioFocusChange: " + typeOfChange);
                    }
                };
        int result =
                audioManager.requestAudioFocus(
                        audioFocusChangeListener,
                        AudioManager.STREAM_VOICE_CALL,
                        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
        if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            Log.d(Config.LOGTAG, "Audio focus request granted for VOICE_CALL streams");
        } else {
            Log.e(Config.LOGTAG, "Audio focus request failed");
        }
        audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
        setMicrophoneMute(false);
        userSelectedAudioDevice = CallIntegration.AudioDevice.NONE;
        selectedAudioDevice = CallIntegration.AudioDevice.NONE;
        audioDevices.clear();
        bluetoothManager.start();
        updateAudioDeviceState();
        registerReceiver(wiredHeadsetReceiver, new IntentFilter(Intent.ACTION_HEADSET_PLUG));
        Log.d(Config.LOGTAG, "AudioManager started");
    }

    @SuppressWarnings("deprecation")
    public void stop() {
        Log.d(Config.LOGTAG, "appRtpAudioManager.stop()");
        Log.d(Config.LOGTAG, AppRTCAudioManager.class.getName() + ".stop()");
        ThreadUtils.checkIsOnMainThread();
        if (amState != AudioManagerState.RUNNING) {
            Log.e(Config.LOGTAG, "Trying to stop AudioManager in incorrect state: " + amState);
            return;
        }
        amState = AudioManagerState.UNINITIALIZED;
        unregisterReceiver(wiredHeadsetReceiver);
        bluetoothManager.stop();
        setSpeakerphoneOn(savedIsSpeakerPhoneOn);
        setMicrophoneMute(savedIsMicrophoneMute);
        audioManager.setMode(AudioManager.MODE_NORMAL);
        audioManager.abandonAudioFocus(audioFocusChangeListener);
        audioFocusChangeListener = null;
        audioManagerEvents = null;
        Log.d(Config.LOGTAG, "appRtpAudioManager.stopped()");
    }

    private void setAudioDeviceInternal(final CallIntegration.AudioDevice device) {
        Log.d(Config.LOGTAG, "setAudioDeviceInternal(device=" + device + ")");
        AppRTCUtils.assertIsTrue(audioDevices.contains(device));
        switch (device) {
            case SPEAKER_PHONE -> setSpeakerphoneOn(true);
            case EARPIECE, WIRED_HEADSET, BLUETOOTH -> setSpeakerphoneOn(false);
            default -> Log.e(Config.LOGTAG, "Invalid audio device selection");
        }
        selectedAudioDevice = device;
    }

    public void setDefaultAudioDevice(final CallIntegration.AudioDevice defaultDevice) {
        ThreadUtils.checkIsOnMainThread();
        switch (defaultDevice) {
            case SPEAKER_PHONE -> defaultAudioDevice = defaultDevice;
            case EARPIECE -> {
                if (hasEarpiece()) {
                    defaultAudioDevice = defaultDevice;
                } else {
                    defaultAudioDevice = CallIntegration.AudioDevice.SPEAKER_PHONE;
                }
            }
            default -> Log.e(Config.LOGTAG, "Invalid default audio device selection");
        }
        Log.d(Config.LOGTAG, "setDefaultAudioDevice(device=" + defaultAudioDevice + ")");
        updateAudioDeviceState();
    }

    public void selectAudioDevice(final CallIntegration.AudioDevice device) {
        ThreadUtils.checkIsOnMainThread();
        if (!audioDevices.contains(device)) {
            Log.e(Config.LOGTAG, "Can not select " + device + " from available " + audioDevices);
        }
        userSelectedAudioDevice = device;
        updateAudioDeviceState();
    }

    public Set<CallIntegration.AudioDevice> getAudioDevices() {
        return ImmutableSet.copyOf(audioDevices);
    }

    public CallIntegration.AudioDevice getSelectedAudioDevice() {
        return selectedAudioDevice;
    }

    private void registerReceiver(BroadcastReceiver receiver, IntentFilter filter) {
        apprtcContext.registerReceiver(receiver, filter);
    }

    private void unregisterReceiver(BroadcastReceiver receiver) {
        apprtcContext.unregisterReceiver(receiver);
    }

    private void setSpeakerphoneOn(boolean on) {
        boolean wasOn = audioManager.isSpeakerphoneOn();
        if (wasOn == on) {
            return;
        }
        audioManager.setSpeakerphoneOn(on);
    }

    private void setMicrophoneMute(boolean on) {
        boolean wasMuted = audioManager.isMicrophoneMute();
        if (wasMuted == on) {
            return;
        }
        audioManager.setMicrophoneMute(on);
    }

    private boolean hasEarpiece() {
        return apprtcContext.getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEPHONY);
    }

    @Deprecated
    private boolean hasWiredHeadset() {
        final AudioDeviceInfo[] devices = audioManager.getDevices(AudioManager.GET_DEVICES_ALL);
        for (AudioDeviceInfo device : devices) {
            final int type = device.getType();
            if (type == AudioDeviceInfo.TYPE_WIRED_HEADSET) {
                Log.d(Config.LOGTAG, "hasWiredHeadset: found wired headset");
                return true;
            } else if (type == AudioDeviceInfo.TYPE_USB_DEVICE) {
                Log.d(Config.LOGTAG, "hasWiredHeadset: found USB audio device");
                return true;
            }
        }
        return false;
    }

    public void updateAudioDeviceState() {
        ThreadUtils.checkIsOnMainThread();
        Log.d(
                Config.LOGTAG,
                "--- updateAudioDeviceState: "
                        + "wired headset="
                        + hasWiredHeadset
                        + ", "
                        + "BT state="
                        + bluetoothManager.getState());
        Log.d(
                Config.LOGTAG,
                "Device status: "
                        + "available="
                        + audioDevices
                        + ", "
                        + "selected="
                        + selectedAudioDevice
                        + ", "
                        + "user selected="
                        + userSelectedAudioDevice);
        if (bluetoothManager.getState() == AppRTCBluetoothManager.State.HEADSET_AVAILABLE
                || bluetoothManager.getState() == AppRTCBluetoothManager.State.HEADSET_UNAVAILABLE
                || bluetoothManager.getState() == AppRTCBluetoothManager.State.SCO_DISCONNECTING) {
            bluetoothManager.updateDevice();
        }
        Set<CallIntegration.AudioDevice> newAudioDevices = new HashSet<>();
        if (bluetoothManager.getState() == AppRTCBluetoothManager.State.SCO_CONNECTED
                || bluetoothManager.getState() == AppRTCBluetoothManager.State.SCO_CONNECTING
                || bluetoothManager.getState() == AppRTCBluetoothManager.State.HEADSET_AVAILABLE) {
            newAudioDevices.add(CallIntegration.AudioDevice.BLUETOOTH);
        }
        if (hasWiredHeadset) {
            newAudioDevices.add(CallIntegration.AudioDevice.WIRED_HEADSET);
        } else {
            newAudioDevices.add(CallIntegration.AudioDevice.SPEAKER_PHONE);
            if (hasEarpiece()) {
                newAudioDevices.add(CallIntegration.AudioDevice.EARPIECE);
            }
        }
        boolean audioDeviceSetUpdated = !audioDevices.equals(newAudioDevices);
        audioDevices = newAudioDevices;
        if (bluetoothManager.getState() == AppRTCBluetoothManager.State.HEADSET_UNAVAILABLE
                && userSelectedAudioDevice == CallIntegration.AudioDevice.BLUETOOTH) {
            userSelectedAudioDevice = CallIntegration.AudioDevice.NONE;
        }
        if (hasWiredHeadset
                && userSelectedAudioDevice == CallIntegration.AudioDevice.SPEAKER_PHONE) {
            userSelectedAudioDevice = CallIntegration.AudioDevice.WIRED_HEADSET;
        }
        if (!hasWiredHeadset
                && userSelectedAudioDevice == CallIntegration.AudioDevice.WIRED_HEADSET) {
            userSelectedAudioDevice = CallIntegration.AudioDevice.SPEAKER_PHONE;
        }
        boolean needBluetoothAudioStart =
                bluetoothManager.getState() == AppRTCBluetoothManager.State.HEADSET_AVAILABLE
                        && (userSelectedAudioDevice == CallIntegration.AudioDevice.NONE
                                || userSelectedAudioDevice
                                        == CallIntegration.AudioDevice.BLUETOOTH);
        boolean needBluetoothAudioStop =
                (bluetoothManager.getState() == AppRTCBluetoothManager.State.SCO_CONNECTED
                                || bluetoothManager.getState()
                                        == AppRTCBluetoothManager.State.SCO_CONNECTING)
                        && (userSelectedAudioDevice != CallIntegration.AudioDevice.NONE
                                && userSelectedAudioDevice
                                        != CallIntegration.AudioDevice.BLUETOOTH);
        if (bluetoothManager.getState() == AppRTCBluetoothManager.State.HEADSET_AVAILABLE
                || bluetoothManager.getState() == AppRTCBluetoothManager.State.SCO_CONNECTING
                || bluetoothManager.getState() == AppRTCBluetoothManager.State.SCO_CONNECTED) {
            Log.d(
                    Config.LOGTAG,
                    "Need BT audio: start="
                            + needBluetoothAudioStart
                            + ", "
                            + "stop="
                            + needBluetoothAudioStop
                            + ", "
                            + "BT state="
                            + bluetoothManager.getState());
        }
        if (needBluetoothAudioStop) {
            bluetoothManager.stopScoAudio();
            bluetoothManager.updateDevice();
        }
        if (needBluetoothAudioStart && !needBluetoothAudioStop) {
            if (!bluetoothManager.startScoAudio()) {
                audioDevices.remove(CallIntegration.AudioDevice.BLUETOOTH);
                audioDeviceSetUpdated = true;
            }
        }
        final CallIntegration.AudioDevice newAudioDevice;
        if (bluetoothManager.getState() == AppRTCBluetoothManager.State.SCO_CONNECTED) {
            newAudioDevice = CallIntegration.AudioDevice.BLUETOOTH;
        } else if (hasWiredHeadset) {
            newAudioDevice = CallIntegration.AudioDevice.WIRED_HEADSET;
        } else {
            newAudioDevice = defaultAudioDevice;
        }
        if (newAudioDevice != selectedAudioDevice || audioDeviceSetUpdated) {
            setAudioDeviceInternal(newAudioDevice);
            Log.d(
                    Config.LOGTAG,
                    "New device status: "
                            + "available="
                            + audioDevices
                            + ", "
                            + "selected="
                            + newAudioDevice);
            if (audioManagerEvents != null) {
                audioManagerEvents.onAudioDeviceChanged(selectedAudioDevice, audioDevices);
            }
        }
        Log.d(Config.LOGTAG, "--- updateAudioDeviceState done");
    }

    public void executeOnMain(final Runnable runnable) {
        ContextCompat.getMainExecutor(apprtcContext).execute(runnable);
    }

    public void startRingBack() {
        this.ringBackFuture =
                JingleManager.SCHEDULED_EXECUTOR_SERVICE.scheduleAtFixedRate(
                        () -> {
                            final var toneGenerator =
                                    new ToneGenerator(
                                            AudioManager.STREAM_MUSIC,
                                            CallIntegration.DEFAULT_TONE_VOLUME);
                            toneGenerator.startTone(ToneGenerator.TONE_CDMA_DIAL_TONE_LITE, 750);
                        },
                        0,
                        3,
                        TimeUnit.SECONDS);
    }

    public void stopRingBack() {
        final var future = this.ringBackFuture;
        if (future == null || future.isDone()) {
            return;
        }
        future.cancel(true);
    }

    public enum AudioManagerState {
        UNINITIALIZED,
        PREINITIALIZED,
        RUNNING,
    }

    public interface AudioManagerEvents {
        void onAudioDeviceChanged(
                CallIntegration.AudioDevice selectedAudioDevice,
                Set<CallIntegration.AudioDevice> availableAudioDevices);
    }

    private class WiredHeadsetReceiver extends BroadcastReceiver {
        private static final int STATE_UNPLUGGED = 0;
        private static final int STATE_PLUGGED = 1;
        private static final int HAS_NO_MIC = 0;
        private static final int HAS_MIC = 1;

        @Override
        public void onReceive(Context context, Intent intent) {
            int state = intent.getIntExtra("state", STATE_UNPLUGGED);
            int microphone = intent.getIntExtra("microphone", HAS_NO_MIC);
            String name = intent.getStringExtra("name");
            Log.d(
                    Config.LOGTAG,
                    "WiredHeadsetReceiver.onReceive"
                            + AppRTCUtils.getThreadInfo()
                            + ": "
                            + "a="
                            + intent.getAction()
                            + ", s="
                            + (state == STATE_UNPLUGGED ? "unplugged" : "plugged")
                            + ", m="
                            + (microphone == HAS_MIC ? "mic" : "no mic")
                            + ", n="
                            + name
                            + ", sb="
                            + isInitialStickyBroadcast());
            hasWiredHeadset = (state == STATE_PLUGGED);
            updateAudioDeviceState();
        }
    }
}
