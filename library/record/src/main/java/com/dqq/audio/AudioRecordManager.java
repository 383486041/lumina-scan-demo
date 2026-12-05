package com.dqq.audio;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Resources;
import android.media.AudioManager;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Handler;
import android.os.Message;
import android.os.SystemClock;
import android.telephony.PhoneStateListener;
import android.telephony.TelephonyManager;
import android.text.TextUtils;
import android.util.Log;

import java.io.File;

public class AudioRecordManager implements Handler.Callback {
    private static final String TAG = "LQR_AudioRecordManager";
    private int RECORD_INTERVAL;
    private String SAVE_PATH;
    private IAudioState mCurAudioState;
    private final Context mContext;
    private final Handler mHandler;
    private AudioManager mAudioManager;
    private MediaRecorder mMediaRecorder;
    private Uri mAudioPath;
    private long smStartRecTime;
    private AudioManager.OnAudioFocusChangeListener mAfChangeListener;
    IAudioState idleState;
    IAudioState recordState;
    IAudioState sendingState;
    IAudioState cancelState;
    IAudioState timerState;
    private IAudioRecordListener mAudioRecordListener;

    private static final int INIT_RECORD = 1;
    private static final int CHECK_DB_CHANGE = 2;
    private static final int CANCEL_RECORD = 3;
    private static final int CONTINUE_RECORD = 4;
    private static final int STOP_RECORD = 5;
    private static final int LOSE_FOCUS = 6;
    private static final int START_RECORD = 7;
    private static final int START_RECORD_CONTINUE = 8;

    @SuppressLint("StaticFieldLeak")
    public static AudioRecordManager mInstance;

    public static AudioRecordManager getInstance(Context context) {
        if (mInstance == null) {
            synchronized (AudioRecordManager.class) {
                if (mInstance == null) {
                    mInstance = new AudioRecordManager(context.getApplicationContext());
                }
            }
        }
        return mInstance;
    }

    private AudioRecordManager(Context context) {
        this.mContext = context;
        this.mHandler = new Handler(this);
        this.RECORD_INTERVAL = 60;
        this.idleState = new AudioRecordManager.IdleState();
        this.recordState = new AudioRecordManager.RecordState();
        this.sendingState = new AudioRecordManager.SendingState();
        this.cancelState = new AudioRecordManager.CancelState();
        this.timerState = new AudioRecordManager.TimerState();
        try {
            TelephonyManager e = (TelephonyManager) this.mContext.getSystemService(Context.TELEPHONY_SERVICE);
            if (e != null) {
                e.listen(new PhoneStateListener() {
                    public void onCallStateChanged(int state, String incomingNumber) {
                        switch (state) {
                            case 1:
                                AudioRecordManager.this.sendEmptyMessage(LOSE_FOCUS);
                            case 0:
                            case 2:
                            default:
                                super.onCallStateChanged(state, incomingNumber);
                        }
                    }
                }, 32);
            }
        } catch (Exception var2) {
            var2.printStackTrace();
        }

        this.mCurAudioState = this.idleState;
        this.idleState.enter();
    }

    public final boolean handleMessage(Message msg) {
        Log.i(TAG, "handleMessage " + msg.what);
        AudioStateMessage m;
        switch (msg.what) {
            case CHECK_DB_CHANGE:
                this.sendEmptyMessage(CHECK_DB_CHANGE);
                break;
            case START_RECORD:
                m = AudioStateMessage.obtain();
                m.what = msg.what;
                m.obj = msg.obj;
                this.sendMessage(m);
                break;
            case START_RECORD_CONTINUE:
                m = AudioStateMessage.obtain();
                m.what = START_RECORD;
                m.obj = msg.obj;
                this.sendMessage(m);
        }

        return false;
    }

    private void initView() {
        if (mAudioRecordListener != null) {
            mAudioRecordListener.initTipView();
        }
    }

    private void setTimeoutView(int counter) {
        if (mAudioRecordListener != null) {
            mAudioRecordListener.setTimeoutTipView(counter);
        }
    }

    private void setRecordingView() {
        if (mAudioRecordListener != null) {
            mAudioRecordListener.setRecordingTipView();
        }
    }

    private void setCancelView() {
        if (mAudioRecordListener != null) {
            mAudioRecordListener.setCancelTipView();
        }
    }

    private void destroyView() {
        Log.d(TAG, "destroyTipView");
        this.mHandler.removeMessages(START_RECORD);
        this.mHandler.removeMessages(START_RECORD_CONTINUE);
        this.mHandler.removeMessages(CHECK_DB_CHANGE);
        if (mAudioRecordListener != null) {
            mAudioRecordListener.destroyTipView();
        }
    }

    public void setMaxVoiceDuration(int maxVoiceDuration) {
        this.RECORD_INTERVAL = maxVoiceDuration;
    }

    public void setAudioSavePath(String path) {
        if (TextUtils.isEmpty(path)) {
            this.SAVE_PATH = mContext.getExternalCacheDir() == null ? mContext.getCacheDir().getAbsolutePath() : mContext.getExternalCacheDir().getAbsolutePath();
        } else {
            this.SAVE_PATH = path;
        }
    }

    public void startRecord() {
        this.mAudioManager = (AudioManager) this.mContext.getSystemService(Context.AUDIO_SERVICE);
        if (mAudioManager == null) {
            Log.d(TAG, "mAudioManager null");
            return;
        }
        if (this.mAfChangeListener != null) {
            this.mAudioManager.abandonAudioFocus(this.mAfChangeListener);
            this.mAfChangeListener = null;
        }

        this.mAfChangeListener = new AudioManager.OnAudioFocusChangeListener() {
            public void onAudioFocusChange(int focusChange) {
                Log.d(TAG, "OnAudioFocusChangeListener " + focusChange);
                if (focusChange == -1) {
                    AudioRecordManager.this.mAudioManager.abandonAudioFocus(AudioRecordManager.this.mAfChangeListener);
                    AudioRecordManager.this.mAfChangeListener = null;
                    AudioRecordManager.this.sendEmptyMessage(LOSE_FOCUS);
                }

            }
        };
        this.sendEmptyMessage(INIT_RECORD);
        if (mAudioRecordListener != null) {
            mAudioRecordListener.onStartRecord();
        }
    }

    public void willCancelRecord() {
        this.sendEmptyMessage(CANCEL_RECORD);
    }

    public void continueRecord() {
        this.sendEmptyMessage(CONTINUE_RECORD);
    }

    public void stopRecord() {
        this.sendEmptyMessage(STOP_RECORD);
    }

    public void destroyRecord() {
        AudioStateMessage msg = new AudioStateMessage();
        msg.obj = true;
        msg.what = STOP_RECORD;
        this.sendMessage(msg);
    }

    void sendMessage(AudioStateMessage message) {
        this.mCurAudioState.handleMessage(message);
    }

    void sendEmptyMessage(int event) {
        AudioStateMessage message = AudioStateMessage.obtain();
        message.what = event;
        this.mCurAudioState.handleMessage(message);
    }

    private void startRec() {
        Log.d(TAG, "startRec");

        try {
            this.muteAudioFocus(this.mAudioManager, true);
            this.mAudioManager.setMode(0);
            this.mMediaRecorder = new MediaRecorder();

            try {
//                Resources e = this.mContext.getResources();
//                int bps = e.getInteger(e.getIdentifier("rc_audio_encoding_bit_rate", "integer", this.mContext.getPackageName()));
                int bps = 7950;
                this.mMediaRecorder.setAudioSamplingRate(8000);
                this.mMediaRecorder.setAudioEncodingBitRate(bps);
            } catch (Resources.NotFoundException var3) {
                var3.printStackTrace();
            }

            this.mMediaRecorder.setAudioChannels(1);
            this.mMediaRecorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            this.mMediaRecorder.setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS);
            this.mMediaRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            this.mAudioPath = Uri.fromFile(new File(SAVE_PATH, System.currentTimeMillis() + "temp.aac"));
            this.mMediaRecorder.setOutputFile(this.mAudioPath.getPath());
            this.mMediaRecorder.prepare();
            this.mMediaRecorder.start();
            Message e1 = Message.obtain();
            e1.what = START_RECORD;
            e1.obj = 10;
            this.mHandler.sendMessageDelayed(e1, this.RECORD_INTERVAL * 1000 - 10000);
        } catch (Exception var4) {
            var4.printStackTrace();
        }

    }

    private boolean checkAudioTimeLength() {
        long delta = SystemClock.elapsedRealtime() - this.smStartRecTime;
        return delta < 1000L;
    }

    private void stopRec() {
        Log.d(TAG, "stopRec");

        try {
            this.muteAudioFocus(this.mAudioManager, false);
            if (this.mMediaRecorder != null) {
                this.mMediaRecorder.stop();
                this.mMediaRecorder.release();
                this.mMediaRecorder = null;
            }
        } catch (Exception var2) {
            var2.printStackTrace();
        }

    }

    private void deleteAudioFile() {
        Log.d(TAG, "deleteAudioFile");
        if (this.mAudioPath != null) {
            File file = new File(this.mAudioPath.getPath());
            if (file.exists()) {
                file.delete();
            }
        }

    }

    private void finishRecord() {
        Log.d(TAG, "finishRecord path = " + this.mAudioPath);
        if (mAudioRecordListener != null) {
            int duration = (int) (SystemClock.elapsedRealtime() - this.smStartRecTime) / 1000;
            mAudioRecordListener.onFinish(this.mAudioPath, duration);
        }
    }

    private void audioDBChanged() {
        if (this.mMediaRecorder != null) {
            int db = this.mMediaRecorder.getMaxAmplitude() / 600;
            if (mAudioRecordListener != null) {
                mAudioRecordListener.onAudioDBChanged(db);
            }
        }

    }

    private void muteAudioFocus(AudioManager audioManager, boolean bMute) {
        if (bMute) {
            audioManager.requestAudioFocus(this.mAfChangeListener, 3, 2);
        } else {
            audioManager.abandonAudioFocus(this.mAfChangeListener);
            this.mAfChangeListener = null;
        }
    }

    class TimerState extends IAudioState {
        TimerState() {
        }

        void handleMessage(AudioStateMessage msg) {
            Log.d(TAG, this.getClass().getSimpleName() + " handleMessage : " + msg.what);
            switch (msg.what) {
                case CANCEL_RECORD:
                    AudioRecordManager.this.setCancelView();
                    AudioRecordManager.this.mCurAudioState = AudioRecordManager.this.cancelState;
                case CONTINUE_RECORD:
                default:
                    break;
                case STOP_RECORD:
                    AudioRecordManager.this.mHandler.postDelayed(new Runnable() {
                        public void run() {
                            AudioRecordManager.this.stopRec();
                            AudioRecordManager.this.finishRecord();
                            AudioRecordManager.this.destroyView();
                        }
                    }, 500L);
                    AudioRecordManager.this.mCurAudioState = AudioRecordManager.this.idleState;
                    AudioRecordManager.this.idleState.enter();
                    break;
                case LOSE_FOCUS:
                    AudioRecordManager.this.stopRec();
                    AudioRecordManager.this.destroyView();
                    AudioRecordManager.this.deleteAudioFile();
                    AudioRecordManager.this.mCurAudioState = AudioRecordManager.this.idleState;
                    AudioRecordManager.this.idleState.enter();
                    break;
                case START_RECORD:
                    int counter = (int) msg.obj;
                    if (counter > 0) {
                        Message message = Message.obtain();
                        message.what = START_RECORD_CONTINUE;
                        message.obj = counter - 1;
                        AudioRecordManager.this.mHandler.sendMessageDelayed(message, 1000L);
                        AudioRecordManager.this.setTimeoutView(counter);
                    } else {
                        AudioRecordManager.this.mHandler.postDelayed(new Runnable() {
                            public void run() {
                                AudioRecordManager.this.stopRec();
                                AudioRecordManager.this.finishRecord();
                                AudioRecordManager.this.destroyView();
                            }
                        }, 500L);
                        AudioRecordManager.this.mCurAudioState = AudioRecordManager.this.idleState;
                    }
            }

        }
    }

    class CancelState extends IAudioState {
        CancelState() {
        }

        void handleMessage(AudioStateMessage msg) {
            Log.d(TAG, this.getClass().getSimpleName() + " handleMessage : " + msg.what);
            switch (msg.what) {
                case INIT_RECORD:
                case CHECK_DB_CHANGE:
                case CANCEL_RECORD:
                default:
                    break;
                case CONTINUE_RECORD:
                    AudioRecordManager.this.setRecordingView();
                    AudioRecordManager.this.mCurAudioState = AudioRecordManager.this.recordState;
                    AudioRecordManager.this.sendEmptyMessage(CHECK_DB_CHANGE);
                    break;
                case STOP_RECORD:
                case LOSE_FOCUS:
                    AudioRecordManager.this.stopRec();
                    AudioRecordManager.this.destroyView();
                    AudioRecordManager.this.deleteAudioFile();
                    AudioRecordManager.this.mCurAudioState = AudioRecordManager.this.idleState;
                    AudioRecordManager.this.idleState.enter();
                    break;
                case START_RECORD:
                    int counter = (int) msg.obj;
                    if (counter > 0) {
                        Message message = Message.obtain();
                        message.what = START_RECORD_CONTINUE;
                        message.obj = counter - 1;
                        AudioRecordManager.this.mHandler.sendMessageDelayed(message, 1000L);
                    } else {
                        AudioRecordManager.this.mHandler.postDelayed(new Runnable() {
                            public void run() {
                                AudioRecordManager.this.stopRec();
                                AudioRecordManager.this.finishRecord();
                                AudioRecordManager.this.destroyView();
                            }
                        }, 500L);
                        AudioRecordManager.this.mCurAudioState = AudioRecordManager.this.idleState;
                        AudioRecordManager.this.idleState.enter();
                    }
            }

        }
    }

    class SendingState extends IAudioState {
        SendingState() {
        }

        void handleMessage(AudioStateMessage message) {
            Log.d(TAG, "SendingState handleMessage " + message.what);
            if (message.what == 9) {
                AudioRecordManager.this.stopRec();
                if ((boolean) message.obj) {
                    AudioRecordManager.this.finishRecord();
                }

                AudioRecordManager.this.destroyView();
                AudioRecordManager.this.mCurAudioState = AudioRecordManager.this.idleState;
            }
        }
    }

    class RecordState extends IAudioState {
        RecordState() {
        }

        void handleMessage(AudioStateMessage msg) {
            Log.d(TAG, this.getClass().getSimpleName() + " handleMessage : " + msg.what);
            switch (msg.what) {
                case CHECK_DB_CHANGE:
                    AudioRecordManager.this.audioDBChanged();
                    AudioRecordManager.this.mHandler.sendEmptyMessageDelayed(CHECK_DB_CHANGE, 150L);
                    break;
                case CANCEL_RECORD:
                    AudioRecordManager.this.setCancelView();
                    AudioRecordManager.this.mCurAudioState = AudioRecordManager.this.cancelState;
                case CONTINUE_RECORD:
                default:
                    break;
                case STOP_RECORD:
                    final boolean checked = AudioRecordManager.this.checkAudioTimeLength();
                    boolean activityFinished = false;
                    if (msg.obj != null) {
                        activityFinished = (boolean) msg.obj;
                    }

                    if (checked && !activityFinished) {
                        if (mAudioRecordListener != null) {
                            mAudioRecordListener.setAudioShortTipView();
                        }
                        AudioRecordManager.this.mHandler.removeMessages(CHECK_DB_CHANGE);
                    }

                    if (!activityFinished && AudioRecordManager.this.mHandler != null) {
                        AudioRecordManager.this.mHandler.postDelayed(new Runnable() {
                            public void run() {
                                AudioStateMessage message = AudioStateMessage.obtain();
                                message.what = 9;
                                message.obj = !checked;
                                AudioRecordManager.this.sendMessage(message);
                            }
                        }, 500L);
                        AudioRecordManager.this.mCurAudioState = AudioRecordManager.this.sendingState;
                    } else {
                        AudioRecordManager.this.stopRec();
                        if (!checked && activityFinished) {
                            AudioRecordManager.this.finishRecord();
                        }

                        AudioRecordManager.this.destroyView();
                        AudioRecordManager.this.mCurAudioState = AudioRecordManager.this.idleState;
                    }
                    break;
                case LOSE_FOCUS:
                    AudioRecordManager.this.stopRec();
                    AudioRecordManager.this.destroyView();
                    AudioRecordManager.this.deleteAudioFile();
                    AudioRecordManager.this.mCurAudioState = AudioRecordManager.this.idleState;
                    AudioRecordManager.this.idleState.enter();
                    break;
                case START_RECORD:
                    int counter = (int) msg.obj;
                    AudioRecordManager.this.setTimeoutView(counter);
                    AudioRecordManager.this.mCurAudioState = AudioRecordManager.this.timerState;
                    if (counter > 0) {
                        Message message = Message.obtain();
                        message.what = START_RECORD_CONTINUE;
                        message.obj = counter - 1;
                        AudioRecordManager.this.mHandler.sendMessageDelayed(message, 1000L);
                    } else {
                        AudioRecordManager.this.mHandler.postDelayed(new Runnable() {
                            public void run() {
                                AudioRecordManager.this.stopRec();
                                AudioRecordManager.this.finishRecord();
                                AudioRecordManager.this.destroyView();
                            }
                        }, 500L);
                        AudioRecordManager.this.mCurAudioState = AudioRecordManager.this.idleState;
                    }
            }

        }
    }

    class IdleState extends IAudioState {
        public IdleState() {
            Log.d(TAG, "IdleState");
        }

        void enter() {
            super.enter();
            if (AudioRecordManager.this.mHandler != null) {
                AudioRecordManager.this.mHandler.removeMessages(START_RECORD);
                AudioRecordManager.this.mHandler.removeMessages(START_RECORD_CONTINUE);
                AudioRecordManager.this.mHandler.removeMessages(CHECK_DB_CHANGE);
            }

        }

        void handleMessage(AudioStateMessage msg) {
            Log.d(TAG, "IdleState handleMessage : " + msg.what);
            if (msg.what == INIT_RECORD) {
                AudioRecordManager.this.initView();
                AudioRecordManager.this.setRecordingView();
                AudioRecordManager.this.startRec();
                AudioRecordManager.this.smStartRecTime = SystemClock.elapsedRealtime();
                AudioRecordManager.this.mCurAudioState = AudioRecordManager.this.recordState;
                AudioRecordManager.this.sendEmptyMessage(CHECK_DB_CHANGE);
            }
        }
    }

    public IAudioRecordListener getAudioRecordListener() {
        return mAudioRecordListener;
    }

    public void setAudioRecordListener(IAudioRecordListener audioRecordListener) {
        mAudioRecordListener = audioRecordListener;
    }
}
