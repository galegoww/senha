package app.cofre

import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.service.autofill.AutofillService
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
import android.service.autofill.SaveInfo
import android.service.autofill.SaveRequest
import android.view.autofill.AutofillId
import java.util.Locale
import java.util.UUID

internal object PendingAutofill {
    const val TICKET = "app.cofre.SAVE_LOGIN_TICKET"
    private val handler = Handler(Looper.getMainLooper())
    private var pending: Pair<String, LoginCandidate>? = null
    private val expire = Runnable { pending = null }

    fun stage(login: LoginCandidate): String {
        val ticket = UUID.randomUUID().toString()
        pending = ticket to login
        handler.removeCallbacks(expire)
        handler.postDelayed(expire, 120_000)
        return ticket
    }

    fun take(ticket: String?): LoginCandidate? {
        val current = pending ?: return null
        if (current.first != ticket) return null
        pending = null
        handler.removeCallbacks(expire)
        return current.second
    }
}

class CofreAutofillService : AutofillService() {
    override fun onFillRequest(request: FillRequest, cancellation: CancellationSignal, callback: FillCallback) {
        val structure = request.fillContexts.lastOrNull()?.structure
        val component = structure?.activityComponent
        if (Build.VERSION.SDK_INT < 28 || structure == null || component == null ||
            component.packageName == packageName || cancellation.isCanceled) {
            callback.onSuccess(null)
            return
        }

        val fields = loginFields(structure)
        val username = fields.filter { it.kind == Kind.Username }.singleOrNull()
        val password = fields.filter { it.kind == Kind.Password }.singleOrNull()
        if (username == null || password == null || username.domain != password.domain) {
            callback.onSuccess(null)
            return
        }

        val clientState = Bundle().apply {
            putParcelable(USER, username.id)
            putParcelable(PASSWORD, password.id)
            putString(PACKAGE, component.packageName)
            putString(DOMAIN, password.domain)
        }
        val saveInfo = SaveInfo.Builder(
            SaveInfo.SAVE_DATA_TYPE_USERNAME or SaveInfo.SAVE_DATA_TYPE_PASSWORD,
            arrayOf(username.id, password.id)
        ).build()
        callback.onSuccess(FillResponse.Builder().setSaveInfo(saveInfo).setClientState(clientState).build())
    }

    @Suppress("DEPRECATION")
    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        val structure = request.fillContexts.lastOrNull()?.structure
        val state = request.clientState
        val source = structure?.activityComponent?.packageName
        if (Build.VERSION.SDK_INT < 28 || structure == null || state == null ||
            source == null || source == packageName || source != state.getString(PACKAGE)) {
            callback.onFailure("Login indisponível.")
            return
        }
        val domain = state.getString(DOMAIN)
        val fields = loginFields(structure)
        val usernameId = state.getParcelable<AutofillId>(USER)
        val passwordId = state.getParcelable<AutofillId>(PASSWORD)
        val username = fields.singleOrNull { it.id == usernameId && it.kind == Kind.Username && it.domain == domain }?.value
        val password = fields.singleOrNull { it.id == passwordId && it.kind == Kind.Password && it.domain == domain }?.value
        if (username.isNullOrBlank() || password.isNullOrEmpty() || username.length > 4096 || password.length > 4096) {
            callback.onFailure("Login indisponível.")
            return
        }

        val ticket = PendingAutofill.stage(LoginCandidate(domain ?: source, username, password))
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(PendingAutofill.TICKET, ticket)
        val review = PendingIntent.getActivity(this, 0, intent,
            PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT)
        callback.onSuccess(review.intentSender)
    }

    private enum class Kind { Username, Password }

    private data class LoginField(
        val id: AutofillId,
        val kind: Kind,
        val domain: String?,
        val value: String?
    )

    private fun loginFields(structure: AssistStructure): List<LoginField> = buildList {
        fun visit(node: AssistStructure.ViewNode, inheritedDomain: String?) {
            val domain = node.webDomain?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
                ?: inheritedDomain
            val attributes = node.htmlInfo?.attributes.orEmpty()
            val autocomplete = attributes.firstOrNull { it.first.equals("autocomplete", true) }
                ?.second?.lowercase(Locale.ROOT)?.split(' ').orEmpty()
            val hints = node.autofillHints.orEmpty().map { it.lowercase(Locale.ROOT) } + autocomplete
            val kind = when {
                "password" in hints || "current-password" in hints -> Kind.Password
                "username" in hints || "emailaddress" in hints || "email" in hints -> Kind.Username
                else -> null
            }
            val id = node.autofillId
            if (kind != null && id != null) {
                add(LoginField(id, kind, domain, node.autofillValue?.takeIf { it.isText }?.textValue?.toString()))
            }
            for (i in 0 until node.childCount) visit(node.getChildAt(i), domain)
        }

        for (i in 0 until structure.windowNodeCount) visit(structure.getWindowNodeAt(i).rootViewNode, null)
    }

    private companion object {
        const val USER = "user"
        const val PASSWORD = "password"
        const val PACKAGE = "package"
        const val DOMAIN = "domain"
    }
}
