// SPDX-License-Identifier: GPL-3.0-or-later
package git.artdeell.mojo.fragments

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.Fragment
import git.artdeell.mojo.AccountWardrobeActivity
import git.artdeell.mojo.GlyvorApplication
import git.artdeell.mojo.R
import git.artdeell.mojo.Tools
import git.artdeell.mojo.authenticator.accounts.Account
import git.artdeell.mojo.authenticator.accounts.Accounts
import git.artdeell.mojo.authenticator.listener.LoginListener
import git.artdeell.mojo.extra.ExtraConstants
import git.artdeell.mojo.extra.ExtraCore
import java.io.File

class AccountManagerFragment : Fragment() {
    companion object {
        const val TAG = "AccountManagerFragment"
        const val EXTRA_ACCOUNT_STORAGE_KEY = "account_storage_key"
    }

    private var accounts by mutableStateOf<List<Account>>(emptyList())
    private var selected by mutableStateOf(0)
    private var revision by mutableStateOf(0)
    private var style by mutableStateOf(AccountStyle())

    private val pickBackground =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri == null) return@registerForActivityResult
            val context = requireContext().applicationContext
            GlyvorApplication.sExecutorService.execute {
                try {
                    val target = File(context.filesDir, "account_background")
                    context.contentResolver.openInputStream(uri)!!.use { input ->
                        target.outputStream().use { input.copyTo(it) }
                    }
                    Tools.runOnUiThread {
                        updateStyle(style.copy(background = target.path, backgroundVersion = System.currentTimeMillis()))
                    }
                } catch (error: Exception) {
                    Tools.runOnUiThread { if (isAdded) Tools.showError(requireContext(), error) }
                }
            }
        }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        style = AccountStyle.load(requireContext())
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                AccountScreen(
                    accounts = accounts,
                    selected = selected,
                    revision = revision,
                    style = style,
                    onStyle = ::updateStyle,
                    onPickBackground = { pickBackground.launch(arrayOf("image/*")) },
                    onAdd = { Tools.swapFragment(requireActivity(), SelectAuthFragment::class.java, SelectAuthFragment.TAG, null) },
                    onSelect = ::select,
                    onCopy = ::copyUuid,
                    onWardrobe = ::openWardrobe,
                    onRefresh = ::refreshLogin,
                    onDelete = ::confirmDelete,
                    onMove = ::move
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    private fun updateStyle(value: AccountStyle) {
        style = value
        context?.let { value.save(it) }
    }

    private fun reload() {
        GlyvorApplication.sExecutorService.execute {
            try {
                val loaded = Accounts.load()
                Tools.runOnUiThread {
                    accounts = loaded.accounts.toList()
                    selected = loaded.selectionIndex
                    revision++
                }
            } catch (error: Exception) {
                Tools.runOnUiThread { if (isAdded) Tools.showError(requireContext(), error) }
            }
        }
    }

    private fun toast(text: String) = Toast.makeText(requireContext(), text, Toast.LENGTH_SHORT).show()

    private fun select(account: Account) {
        Accounts.setCurrent(account)
        ExtraCore.setValue(ExtraConstants.REFRESH_ACCOUNT_SPINNER, true)
        toast(getString(R.string.account_manager_switched, account.username))
        reload()
    }

    private fun move(from: Int, to: Int) {
        if (from !in accounts.indices || to !in accounts.indices) return
        val ordered = accounts.toMutableList()
        ordered.add(to, ordered.removeAt(from))
        try {
            Accounts.reorder(ordered)
            reload()
        } catch (error: Exception) {
            Tools.showError(requireContext(), error)
        }
    }

    private fun copyUuid(account: Account) {
        val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Minecraft UUID", account.profileId))
        toast(getString(R.string.account_manager_uuid_copied))
    }

    private fun openWardrobe(account: Account) {
        val key = account.storageKey ?: return
        startActivity(Intent(requireContext(), AccountWardrobeActivity::class.java)
            .putExtra(EXTRA_ACCOUNT_STORAGE_KEY, key))
    }

    private fun refreshLogin(account: Account) {
        if (!account.authType.requiresLogin()) return
        try {
            val fresh = account.reload() ?: throw java.io.IOException("Could not reload this saved account.")
            account.authType.createAuth().refreshAccount(object : LoginListener {
                override fun onLoginDone(refreshed: Account?) {
                    Tools.runOnUiThread {
                        ExtraCore.setValue(ExtraConstants.REFRESH_ACCOUNT_SPINNER, true)
                        if (isAdded) {
                            toast(getString(R.string.account_manager_refreshed))
                            reload()
                        }
                    }
                }
                override fun onLoginError(error: Throwable) {
                    Tools.runOnUiThread { if (isAdded) Tools.showError(requireContext(), error) }
                }
                override fun onLoginProgress(step: Int) {}
                override fun setMaxLoginProgress(max: Int) {}
            }, fresh)
        } catch (error: Exception) {
            Tools.showError(requireContext(), error)
        }
    }

    private fun confirmDelete(account: Account) {
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.account_manager_delete_title)
            .setMessage(getString(R.string.account_manager_delete_message, account.username))
            .setNegativeButton(R.string.global_no, null)
            .setPositiveButton(R.string.account_manager_delete) { _, _ ->
                val index = accounts.indexOfFirst { it.storageKey == account.storageKey }
                if (index == selected && accounts.size > 1) Accounts.setCurrent(accounts[if (index == 0) 1 else 0])
                Accounts.delete(account)
                ExtraCore.setValue(ExtraConstants.REFRESH_ACCOUNT_SPINNER, true)
                toast(getString(R.string.account_manager_deleted))
                reload()
            }
            .show()
    }
}
