package io.legado.app.help.tts

import android.content.Intent
import android.content.pm.PackageManager
import android.speech.tts.TextToSpeech

/**
 * 已安装的系统朗读引擎, 按系统声明的优先级排序。
 *
 * 与原版 `TextToSpeech.engines` 同一查询条件; 直接查 TTS 服务, 不必只为列出引擎而先连接一个引擎。
 */
fun PackageManager.installedTtsEngines(): List<SystemTtsEngineInfo> =
    queryIntentServices(
        Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE),
        PackageManager.MATCH_DEFAULT_ONLY,
    )
        .sortedByDescending { it.priority }
        .map { SystemTtsEngineInfo(it.loadLabel(this).toString(), it.serviceInfo.packageName) }
        .distinctBy { it.packageName }
