package io.legado.app.service;

import android.content.Intent;
import android.media.AudioFormat;
import android.os.SystemClock;
import android.speech.tts.SynthesisCallback;
import android.speech.tts.SynthesisRequest;
import android.speech.tts.TextToSpeech;
import android.speech.tts.TextToSpeechService;

/**
 * 测试用朗读引擎: 不发声, 被连接时、每收到一段文字时各发一条广播。
 *
 * 运行在测试包自己的进程里, 那里没有 Kotlin 运行库 (构建时与被测应用去重), 所以用 Java 写。
 */
public class FakeTtsEngineService extends TextToSpeechService {

    public static final String ACTION_CONNECTED = "io.legado.app.test.FAKE_TTS_CONNECTED";
    public static final String ACTION_SPEAK = "io.legado.app.test.FAKE_TTS_SPEAK";
    public static final String EXTRA_SPEECH_RATE = "speechRate";
    /** 含这个词的文字会像真引擎那样逐字报告进度 (播的是静音, 每字 60 毫秒)。 */
    public static final String WORD_PROGRESS_MARKER = "逐字";

    private static final int SAMPLE_RATE = 16000;
    private static final int FRAMES_PER_CHAR = SAMPLE_RATE * 60 / 1000;

    private volatile boolean stopped;

    @Override
    public void onCreate() {
        super.onCreate();
        sendBroadcast(new Intent(ACTION_CONNECTED));
    }

    @Override
    protected int onIsLanguageAvailable(String lang, String country, String variant) {
        return TextToSpeech.LANG_AVAILABLE;
    }

    @Override
    protected String[] onGetLanguage() {
        return new String[]{"eng", "USA", ""};
    }

    @Override
    protected int onLoadLanguage(String lang, String country, String variant) {
        return TextToSpeech.LANG_AVAILABLE;
    }

    @Override
    protected void onStop() {
        stopped = true;
    }

    @Override
    protected void onSynthesizeText(SynthesisRequest request, SynthesisCallback callback) {
        sendBroadcast(new Intent(ACTION_SPEAK).putExtra(EXTRA_SPEECH_RATE, request.getSpeechRate()));
        String text = request.getCharSequenceText().toString();
        if (text.contains(WORD_PROGRESS_MARKER)) {
            speakWithWordProgress(text, callback);
            return;
        }
        // 装作念了一小会儿, 免得瞬间念完整本书
        SystemClock.sleep(300);
        callback.done();
    }

    private void speakWithWordProgress(String text, SynthesisCallback callback) {
        stopped = false;
        callback.start(SAMPLE_RATE, AudioFormat.ENCODING_PCM_16BIT, 1);
        byte[] silence = new byte[FRAMES_PER_CHAR * 2];
        for (int index = 0; index < text.length() && !stopped; index++) {
            callback.rangeStart(index * FRAMES_PER_CHAR, index, index + 1);
            if (callback.audioAvailable(silence, 0, silence.length) != TextToSpeech.SUCCESS) return;
        }
        callback.done();
    }
}
