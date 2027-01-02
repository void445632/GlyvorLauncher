package git.artdeell.mojo.fragments;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Bitmap;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

import java.io.IOException;

import git.artdeell.mojo.GlyvorApplication;
import git.artdeell.mojo.R;
import git.artdeell.mojo.Tools;
import git.artdeell.mojo.authenticator.AuthType;
import git.artdeell.mojo.authenticator.accounts.Account;
import git.artdeell.mojo.authenticator.accounts.Accounts;
import git.artdeell.mojo.extra.ExtraConstants;
import git.artdeell.mojo.extra.ExtraCore;

public class AccountManagerFragment extends Fragment {
    public static final String TAG = "AccountManagerFragment";

    private LinearLayout mAccountList;
    private View mEmptyState;
    private TextView mCountLabel;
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
        mCountLabel = view.findViewById(R.id.account_manager_count);
        mInflater = LayoutInflater.from(requireContext());

        view.findViewById(R.id.account_manager_add).setOnClickListener(v -> openAddAccount());
        refreshAccounts();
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
                });
            } catch (IOException exception) {
                Activity activity = getActivity();
                if (activity == null) return;
                activity.runOnUiThread(() -> {
                    if (isAdded()) {
                        Tools.showError(requireContext(), exception);
                    }
                });
            }
        });
    }

    private void renderAccounts() {
        if (mAccounts == null) return;

        mAccountList.removeAllViews();
        int count = mAccounts.accounts.size();
        mCountLabel.setText(getResources().getQuantityString(
                R.plurals.account_manager_saved_count, count, count));

        mEmptyState.setVisibility(count == 0 ? View.VISIBLE : View.GONE);
        mAccountList.setVisibility(count == 0 ? View.GONE : View.VISIBLE);

        for (int i = 0; i < count; i++) {
            final Account account = mAccounts.accounts.get(i);
            final int position = i;
            View row = mInflater.inflate(R.layout.item_account_manager, mAccountList, false);

            ImageView avatar = row.findViewById(R.id.account_manager_avatar);
            TextView username = row.findViewById(R.id.account_manager_username);
            TextView type = row.findViewById(R.id.account_manager_type);
            TextView use = row.findViewById(R.id.account_manager_use);
            ImageButton delete = row.findViewById(R.id.account_manager_delete);

            Bitmap face = account.getSkinFace();
            if (face != null) {
                avatar.setImageBitmap(face);
            } else {
                avatar.setImageResource(R.drawable.ic_account_avatar);
            }

            username.setText(account.username == null || account.username.isEmpty()
                    ? getString(R.string.unnamed) : account.username);
            type.setText(getAccountTypeLabel(account.authType));

            boolean isActive = position == mAccounts.selectionIndex;
            if (isActive) {
                use.setText(R.string.account_manager_active);
                use.setEnabled(false);
                use.setAlpha(0.55f);
            } else {
                use.setText(R.string.account_manager_use);
                use.setEnabled(true);
                use.setAlpha(1f);
                use.setOnClickListener(v -> selectAccount(account));
            }

            delete.setOnClickListener(v -> confirmDelete(account, position));
            mAccountList.addView(row);
        }
    }

    private String getAccountTypeLabel(AuthType authType) {
        if (authType == AuthType.MICROSOFT) {
            return getString(R.string.account_manager_type_microsoft);
        }
        if (authType == AuthType.ELY_BY) {
            return getString(R.string.account_manager_type_elyby);
        }
        if (authType != null && "AUTH_SERVER".equals(authType.name())) {
            return getString(R.string.account_manager_type_auth_server);
        }
        if (authType == AuthType.LOCAL) {
            return getString(R.string.account_manager_type_local);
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

    private void confirmDelete(Account account, int position) {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.account_manager_delete_title)
                .setMessage(getString(R.string.account_manager_delete_message, account.username))
                .setNegativeButton(R.string.global_no, null)
                .setPositiveButton(R.string.account_manager_delete, (dialog, which) -> deleteAccount(account, position))
                .show();
    }

    private void deleteAccount(Account account, int position) {
        if (mAccounts == null) return;

        try {
            // If the active profile is being removed, select another saved profile
            // first so the launcher does not retain a stale selected-account path.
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
}
