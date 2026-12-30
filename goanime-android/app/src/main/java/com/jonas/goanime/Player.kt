package com.jonas.goanime

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.jonas.goanime.source.StreamOption

/**
 * Reprodução leve: Intent ACTION_VIEW genérico para o player escolhido pelo Android.
 * Sem ExoPlayer/Media3 — APK pequeno e player é o do usuário.
 *
 * Headers da opção são enviados nos extras conhecidos pelos players Android
 * compatíveis; fontes com URL final assinada seguem funcionando.
 */
object Player {
    /** Retorna null se abriu; senão a mensagem amigável pra UI. */
    fun open(context: Context, option: StreamOption, title: String): String? {
        val safeUrl = try {
            UrlPolicy.requireAllowedHttps(option.url, resolveDns = false).toString()
        } catch (e: Exception) {
            return "Link de vídeo inválido ou inseguro."
        }
        if (BuildConfig.DEBUG) Log.d("MaouPlay", "open title=$title")
        val uri = Uri.parse(safeUrl)
        fun applyHeaders(intent: Intent) {
            val opts = arrayListOf<String>()
            option.referer.takeIf { it.isNotBlank() }?.let { ref ->
                opts += "--http-referrer=$ref"
                intent.putExtra("http-referer", ref)
            }
            option.userAgent.takeIf { it.isNotBlank() }?.let { ua ->
                opts += "--http-user-agent=$ua"
            }
            if (opts.isNotEmpty()) intent.putStringArrayListExtra("options", opts)
            intent.putExtra("title", title)
        }

        val generic = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/*")
            applyHeaders(this)
        }
        try {
            context.startActivity(Intent.createChooser(generic, title))
            return null
        } catch (e: ActivityNotFoundException) {
            return "Nenhum player de vídeo encontrado no celular."
        } catch (e: Exception) {
            return "Não consegui abrir o player: ${e.message ?: "erro desconhecido"}"
        }
    }
}
