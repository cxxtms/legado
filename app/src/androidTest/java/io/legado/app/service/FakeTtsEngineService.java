package io.legado.app.service;

import android.content.Intent;
import android.speech.tts.SynthesisCallback;
import android.speech.tts.SynthesisRequest;
import android.speech.tts.TextToSpeech;
import android.speech.tts.TextToSpeechService;

/**
 * 测试用朗读引擎: 不发声, 只在被连接时发一条广播。
 *
 * 运行在测试包自己的进程里, 那里没有 Kotlin 运行库 (构建时与被测应用去重), 所以用 Java 写。
 */
public class FakeTtsEngineService extends TextToSpeechService {

    public static final String ACTION_CONNECTED = "io.legado.app.test.FAKE_TTS_CONNECTED";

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
    }

    @Override
    protected void onSynthesizeText(SynthesisRequest request, SynthesisCallback callback) {
        callback.done();
    }
}
