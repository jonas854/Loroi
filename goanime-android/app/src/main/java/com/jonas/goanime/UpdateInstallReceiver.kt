package com.jonas.goanime

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log

/**
 * Recebe o resultado do PackageInstaller. O caso STATUS_PENDING_USER_ACTION é
 * obrigatório: o Android entrega o Intent da tela de confirmação aqui e ele
 * precisa ser aberto pelo app, senão o instalador nunca aparece.
 */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != UpdateChecker.INSTALL_STATUS_ACTION) return
        val status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS,
            PackageInstaller.STATUS_FAILURE,
        )
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmation = confirmationIntent(intent)
                if (confirmation != null) {
                    confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    val opened = runCatching { context.startActivity(confirmation) }.isSuccess
                    if (opened) {
                        UpdateChecker.recordInstallStatus(
                            context,
                            "Confirme a instalação na tela do Android.",
                        )
                    } else {
                        Log.e(TAG, "Falha ao abrir confirmação do instalador.")
                        UpdateChecker.recordInstallStatus(
                            context,
                            "Não foi possível abrir a tela de instalação do Android.",
                        )
                    }
                } else {
                    UpdateChecker.recordInstallStatus(
                        context,
                        "O instalador do Android não enviou a tela de confirmação.",
                    )
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                Log.i(TAG, "Instalação da atualização concluída.")
                UpdateChecker.recordInstallStatus(context, "Atualização instalada com sucesso.")
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                Log.w(TAG, "Instalação da atualização cancelada (status=$status).")
                UpdateChecker.recordInstallStatus(context, "Instalação cancelada.")
            }
            else -> {
                Log.w(TAG, "Falha na instalação da atualização (status=$status).")
                UpdateChecker.recordInstallStatus(
                    context,
                    "Não foi possível instalar a atualização. Tente baixar novamente.",
                )
            }
        }
    }

    private fun confirmationIntent(intent: Intent): Intent? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_CONFIRMATION_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_CONFIRMATION_INTENT)
        }
    }

    companion object {
        private const val TAG = "MaouUpdate"
        private const val EXTRA_CONFIRMATION_INTENT = "android.content.pm.extra.INTENT"
    }
}
