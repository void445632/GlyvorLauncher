package git.artdeell.mojo.fragments;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.DragEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.graphics.Bitmap;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Locale;

import git.artdeell.mojo.AccountWardrobeActivity;
import git.artdeell.mojo.GlyvorApplication;
import git.artdeell.mojo.R;
import git.artdeell.mojo.Tools;
import git.artdeell.mojo.authenticator.AuthType;
import git.artdeell.mojo.authenticator.accounts.Account;
import git.artdeell.mojo.authenticator.accounts.AccountCapeCollection;
import git.artdeell.mojo.authenticator.accounts.Accounts;
import git.artdeell.mojo.authenticator.listener.LoginListener;
import git.artdeell.mojo.extra.ExtraConstants;
import git.artdeell.mojo.extra.ExtraCore;

public class AccountManagerFragment extends Fragment {
    public static final String TAG = "AccountManagerFragment";
    public static final String EXTRA_ACCOUNT_STORAGE_KEY = "account_storage_key";

    private LinearLayout mAccountList;
    private View mEmptyState;
    private View mPlayerPanel;
    private TextView mCountLabel;
    private TextView mPlayerName;
    private TextView mPlayerType;
    private TextView mPlayerUuid;
    private WebView mPlayerPreview;
    private boolean mPreviewReady;
    private Accounts mAccounts;
    private LayoutInflater mInflater;

    public AccountManagerFragment() {
        super(R.layout.fragment_account_manager);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mAccountList = view.findViewById(R.id.account_manager_list);
        mEmptyState = view.findViewById(R.id.account_manager_empty);
        mPlayerPanel = view.findViewById(R.id.account_manager_player_panel);
        mCountLabel = view.findViewById(R.id.account_manager_count);
        mPlayerName = view.findViewById(R.id.account_manager_player_name);
        mPlayerType = view.findViewById(R.id.account_manager_player_type);
        mPlayerUuid = view.findViewById(R.id.account_manager_player_uuid);
        mPlayerPreview = view.findViewById(R.id.account_manager_player_preview);
        mInflater = LayoutInflater.from(requireContext());

        configurePlayerPreview();
        view.findViewById(R.id.account_manager_add).setOnClickListener(v -> openAddAccount());
        view.findViewById(R.id.account_manager_player_copy).setOnClickListener(v -> {
            Account active = getSelectedAccount();
            if (active != null) copyUuid(active);
        });
        view.findViewById(R.id.account_manager_player_wardrobe).setOnClickListener(v ->
                openWardrobe(getSelectedAccount()));
        refreshAccounts();
    }

    private void configurePlayerPreview() {
        if (mPlayerPreview == null) return;
        mPlayerPreview.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        mPlayerPreview.setOverScrollMode(View.OVER_SCROLL_NEVER);
        mPlayerPreview.setVerticalScrollBarEnabled(false);
        mPlayerPreview.setHorizontalScrollBarEnabled(false);
        WebSettings settings = mPlayerPreview.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setAllowFileAccessFromFileURLs(true);
        mPlayerPreview.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                mPreviewReady = true;
                updatePlayerPreview();
            }
        });
        mPlayerPreview.loadUrl("file:///android_asset/skinview/skinview.html");
    }

    private void openAddAccount() {
        if (!isAdded()) return;
        Tools.swapFragment(requireActivity(), SelectAuthFragment.class, SelectAuthFragment.TAG, null);
    }

    private void refreshAccounts() {
        GlyvorApplication.sExecutorService.execute(() -> {
            try {
                Accounts loaded = Accounts.load();
                Activity activity = getActivity();
                if (activity == null) return;
                activity.runOnUiThread(() -> {
                    if (!isAdded()) return;
                    mAccounts = loaded;
                    renderAccounts();
                    updatePlayerPreview();
                });
            } catch (IOException exception) {
                Activity activity = getActivity();
                if (activity == null) return;
                activity.runOnUiThread(() -> {
                    if (isAdded()) Tools.showError(requireContext(), exception);
                });
            }
        });
    }

    private Account getSelectedAccount() {
        if (mAccounts == null || mAccounts.accounts.isEmpty()) return null;
        int index = mAccounts.selectionIndex;
        if (index < 0 || index >= mAccounts.accounts.size()) index = 0;
        return mAccounts.accounts.get(index);
    }

    private void updatePlayerPreview() {
        Account account = getSelectedAccount();
        if (mPlayerPanel != null) mPlayerPanel.setVisibility(account == null ? View.GONE : View.VISIBLE);
        if (account == null) return;

        mPlayerName.setText(account.username == null || account.username.isEmpty()
                ? getString(R.string.unnamed) : account.username);
        mPlayerType.setText(getAccountTypeLabel(account.authType));
        mPlayerUuid.setText(account.profileId == null ? "UUID unavailable" : account.profileId);

        if (!mPreviewReady || mPlayerPreview == null) return;
        String skinUrl = null;
        if (account.authType != null && account.authType.skinUrl != null && account.username != null) {
            skinUrl = String.format(Locale.US, account.authType.skinUrl, Uri.encode(account.username));
        }
        String profileId = account.profileId == null ? account.username : account.profileId;
        String safeId = profileId == null ? "unknown-profile" : profileId.replaceAll("[^A-Za-z0-9._-]", "_");
        File localSkin = new File(new File(new File(Tools.DIR_ACCOUNT_NEW, "wardrobe"), safeId), "skin.png");
        if (localSkin.isFile()) skinUrl = Uri.fromFile(localSkin).toString();
        File cape = AccountCapeCollection.getActiveCapeFile(profileId);
        String capeUrl = cape == null ? null : Uri.fromFile(cape).toString();
        String skinArg = skinUrl == null ? "null" : JSONObject.quote(skinUrl);
        String capeArg = capeUrl == null ? "null" : JSONObject.quote(capeUrl);
        String script = "loadSkinAndCape(" + skinArg + ",\"auto-detect\"," + capeArg + ");";
        mPlayerPreview.evaluateJavascript(script, null);
    }

    private void renderAccounts() {
        if (mAccounts == null) return;
        mAccountList.removeAllViews();
        int count = mAccounts.accounts.size();
        mCountLabel.setText(getResources().getQuantityString(
                R.plurals.account_manager_saved_count, count, count));
        mEmptyState.setVisibility(count == 0 ? View.VISIBLE : View.GONE);
        mAccountList.setVisibility(count == 0 ? View.GONE : View.VISIBLE);
        mPlayerPanel.setVisibility(count == 0 ? View.GONE : View.VISIBLE);

        for (int i = 0; i < count; i++) {
            Account account = mAccounts.accounts.get(i);
            View row = mInflater.inflate(R.layout.item_account_manager, mAccountList, false);
            ImageView avatar = row.findViewById(R.id.account_manager_avatar);
            TextView username = row.findViewById(R.id.account_manager_username);
            TextView type = row.findViewById(R.id.account_manager_type);
            TextView use = row.findViewById(R.id.account_manager_use);
            TextView refresh = row.findViewById(R.id.account_manager_refresh);
            TextView copy = row.findViewById(R.id.account_manager_copy_uuid);
            TextView wardrobe = row.findViewById(R.id.account_manager_wardrobe);
            TextView delete = row.findViewById(R.id.account_manager_delete);
            TextView drag = row.findViewById(R.id.account_manager_drag);

            loadAvatarAsync(account, avatar);
            username.setText(account.username == null || account.username.isEmpty()
                    ? getString(R.string.unnamed) : account.username);
            type.setText(getAccountTypeLabel(account.authType));

            boolean active = i == mAccounts.selectionIndex;
            use.setText(active ? R.string.account_manager_active : R.string.account_manager_use);
            use.setEnabled(!active);
            use.setAlpha(active ? 0.55f : 1f);
            use.setOnClickListener(v -> selectAccount(account));
            copy.setOnClickListener(v -> copyUuid(account));
            wardrobe.setOnClickListener(v -> openWardrobe(account));
            refresh.setVisibility(account.authType != null && account.authType.requiresLogin()
                    ? View.VISIBLE : View.GONE);
            refresh.setOnClickListener(v -> refreshAccount(account));
            delete.setOnClickListener(v -> confirmDelete(account));
            drag.setOnLongClickListener(v -> {
                android.content.ClipData data = ClipData.newPlainText("account", "");
                return v.startDrag(data, new View.DragShadowBuilder(row), account, 0);
            });
            row.setOnDragListener((target, event) -> handleAccountDrag(target, event, account));
            mAccountList.addView(row);
        }
    }

    private void loadAvatarAsync(Account account, ImageView target) {
        target.setImageResource(R.drawable.ic_account_avatar);
        String storageKey = account.getStorageKey();
        target.setTag(storageKey);
        GlyvorApplication.sExecutorService.execute(() -> {
            Bitmap face = account.getSkinFace();
            Activity activity = getActivity();
            if (activity == null || face == null || face.isRecycled()) return;
            activity.runOnUiThread(() -> {
                if (!isAdded() || !face.isRecycled()
                        && storageKey != null && storageKey.equals(target.getTag())) {
                    if (!face.isRecycled()) target.setImageBitmap(face);
                }
            });
        });
    }

    private boolean handleAccountDrag(View target, DragEvent event, Account targetAccount) {
        switch (event.getAction()) {
            case DragEvent.ACTION_DRAG_STARTED:
                return event.getLocalState() instanceof Account;
            case DragEvent.ACTION_DRAG_ENTERED:
                target.setAlpha(0.72f);
                return true;
            case DragEvent.ACTION_DRAG_EXITED:
                target.setAlpha(1f);
                return true;
            case DragEvent.ACTION_DROP:
                target.setAlpha(1f);
                Account dragged = (Account) event.getLocalState();
                if (dragged == targetAccount || mAccounts == null) return true;
                ArrayList<Account> ordered = new ArrayList<>(mAccounts.accounts);
                int from = ordered.indexOf(dragged);
                int to = ordered.indexOf(targetAccount);
                if (from < 0 || to < 0) return true;
                ordered.remove(from);
                ordered.add(Math.min(to, ordered.size()), dragged);
                try {
                    Accounts.reorder(ordered);
                    refreshAccounts();
                } catch (IOException error) {
                    Tools.showError(requireContext(), error);
                }
                return true;
            case DragEvent.ACTION_DRAG_ENDED:
                target.setAlpha(1f);
                return true;
            default:
                return true;
        }
    }

    private String getAccountTypeLabel(AuthType authType) {
        if (authType == AuthType.MICROSOFT) return getString(R.string.account_manager_type_microsoft);
        if (authType == AuthType.ELY_BY) return getString(R.string.account_manager_type_elyby);
        if (authType != null && "AUTH_SERVER".equals(authType.name())) {
            return getString(R.string.account_manager_type_auth_server);
        }
        return getString(R.string.account_manager_type_local);
    }

    private void selectAccount(Account account) {
        try {
            Accounts.setCurrent(account);
            ExtraCore.setValue(ExtraConstants.REFRESH_ACCOUNT_SPINNER, true);
            Toast.makeText(requireContext(),
                    getString(R.string.account_manager_switched, account.username),
                    Toast.LENGTH_SHORT).show();
            refreshAccounts();
        } catch (Exception exception) {
            Tools.showError(requireContext(), exception);
        }
    }

    private void copyUuid(Account account) {
        String uuid = account.profileId == null ? "" : account.profileId;
        if (uuid.isEmpty()) {
            Toast.makeText(requireContext(), "UUID unavailable", Toast.LENGTH_SHORT).show();
            return;
        }
        ClipboardManager clipboard = (ClipboardManager) requireContext()
                .getSystemService(android.content.Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("Minecraft UUID", uuid));
            Toast.makeText(requireContext(), R.string.account_manager_uuid_copied, Toast.LENGTH_SHORT).show();
        }
    }

    private void openWardrobe(Account account) {
        if (account == null) return;
        String key = account.getStorageKey();
        if (key == null) return;
        Intent intent = new Intent(requireContext(), AccountWardrobeActivity.class);
        intent.putExtra(EXTRA_ACCOUNT_STORAGE_KEY, key);
        startActivity(intent);
    }

    private void refreshAccount(Account account) {
        if (account == null || account.authType == null || !account.authType.requiresLogin()) return;
        try {
            Account fresh = account.reload();
            if (fresh == null) throw new IOException("Could not reload this saved account.");
            account.authType.createAuth().refreshAccount(new LoginListener() {
                @Override public void onLoginDone(Account refreshed) {
                    Toast.makeText(requireContext(), R.string.account_manager_refreshed, Toast.LENGTH_SHORT).show();
                    ExtraCore.setValue(ExtraConstants.REFRESH_ACCOUNT_SPINNER, true);
                    refreshAccounts();
                }
                @Override public void onLoginError(Throwable error) {
                    Tools.runOnUiThread(() -> {
                        if (isAdded()) Tools.showError(requireContext(), error);
                    });
                }
                @Override public void onLoginProgress(int step) {}
                @Override public void setMaxLoginProgress(int max) {}
            }, fresh);
        } catch (Exception error) {
            Tools.showError(requireContext(), error);
        }
    }

    private void confirmDelete(Account account) {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.account_manager_delete_title)
                .setMessage(getString(R.string.account_manager_delete_message, account.username))
                .setNegativeButton(R.string.global_no, null)
                .setPositiveButton(R.string.account_manager_delete, (dialog, which) -> deleteAccount(account))
                .show();
    }

    private void deleteAccount(Account account) {
        if (mAccounts == null) return;
        try {
            int position = mAccounts.accounts.indexOf(account);
            if (position == mAccounts.selectionIndex && mAccounts.accounts.size() > 1) {
                int replacementIndex = position == 0 ? 1 : 0;
                Accounts.setCurrent(mAccounts.accounts.get(replacementIndex));
            }
            Accounts.delete(account);
            ExtraCore.setValue(ExtraConstants.REFRESH_ACCOUNT_SPINNER, true);
            Toast.makeText(requireContext(), R.string.account_manager_deleted, Toast.LENGTH_SHORT).show();
            refreshAccounts();
        } catch (Exception exception) {
            Tools.showError(requireContext(), exception);
        }
    }

    @Override
    public void onDestroyView() {
        if (mPlayerPreview != null) {
            mPlayerPreview.loadUrl("about:blank");
            mPlayerPreview.stopLoading();
            mPlayerPreview.destroy();
            mPlayerPreview = null;
        }
        mPreviewReady = false;
        super.onDestroyView();
    }
}
