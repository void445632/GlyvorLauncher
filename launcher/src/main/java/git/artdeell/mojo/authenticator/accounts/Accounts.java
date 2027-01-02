package git.artdeell.mojo.authenticator.accounts;

import android.util.Log;

import git.artdeell.mojo.Tools;
import git.artdeell.mojo.authenticator.AuthType;
import git.artdeell.mojo.prefs.LauncherPreferences;
import git.artdeell.mojo.utils.FileUtils;
import git.artdeell.mojo.utils.JSONUtils;

import org.json.JSONArray;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class Accounts {
    private static final String PROFILE_PREF_FILE = "selected_account_file";
    private static final String ORDER_FILE_NAME = "account-order.json";

    public final List<Account> accounts;
    public final int selectionIndex;

    private Accounts(List<Account> accounts, int selectionIndex) {
        this.accounts = accounts;
        this.selectionIndex = selectionIndex;
    }

    public static Accounts load() throws IOException {
        File accountsDir = new File(Tools.DIR_ACCOUNT_NEW);
        synchronized (Accounts.class) {
            FileUtils.ensureDirectory(accountsDir);
        }
        File[] accountFiles = accountsDir.listFiles();
        if (accountFiles == null) throw new IOException("Failed to create account directory");

        ArrayList<Account> accounts = new ArrayList<>(accountFiles.length);
        for (File accFile : accountFiles) {
            // Wardrobe folders and the separate ordering index are not account records.
            if (!accFile.isFile() || ORDER_FILE_NAME.equals(accFile.getName())) continue;
            Account account = loadAccount(accFile);
            if (account != null) accounts.add(account);
        }

        applySavedOrder(accounts);
        String selectedAccount = getSelectedAccount();
        int selectedAccountIdx = 0;
        for (int i = 0; i < accounts.size(); i++) {
            File location = accounts.get(i).mSaveLocation;
            if (location != null && location.getName().equals(selectedAccount)) {
                selectedAccountIdx = i;
                break;
            }
        }
        accounts.trimToSize();
        return new Accounts(Collections.unmodifiableList(accounts), selectedAccountIdx);
    }

    private static Account loadAccount(File source) {
        Account acc;
        try {
            acc = JSONUtils.readFromFile(source, Account.class);
        } catch (Exception e) {
            Log.w("Accounts", "Failed to load account", e);
            return null;
        }
        if (acc == null) return null;
        acc.mSaveLocation = source;

        if (acc.accessToken == null) acc.accessToken = "0";
        if (acc.profileId == null) acc.profileId = "00000000-0000-0000-0000-000000000000";
        if (acc.username == null) acc.username = "0";
        if (acc.refreshToken == null) acc.refreshToken = "0";
        if (acc.authType == null) acc.authType = acc.isMicrosoft ? AuthType.MICROSOFT : AuthType.LOCAL;
        return acc;
    }

    private static void applySavedOrder(ArrayList<Account> accounts) {
        File orderFile = new File(Tools.DIR_ACCOUNT_NEW, ORDER_FILE_NAME);
        if (!orderFile.isFile()) return;

        try (FileInputStream input = new FileInputStream(orderFile)) {
            byte[] bytes = new byte[(int) Math.min(orderFile.length(), 256 * 1024)];
            int length = input.read(bytes);
            if (length <= 0) return;
            JSONArray order = new JSONArray(new String(bytes, 0, length, StandardCharsets.UTF_8));
            Map<String, Account> byFileName = new HashMap<>();
            for (Account account : accounts) {
                if (account.mSaveLocation != null) {
                    byFileName.put(account.mSaveLocation.getName(), account);
                }
            }

            ArrayList<Account> sorted = new ArrayList<>(accounts.size());
            for (int i = 0; i < order.length(); i++) {
                Account account = byFileName.remove(order.optString(i, ""));
                if (account != null) sorted.add(account);
            }
            // Keep the filesystem order for accounts added after the last reorder.
            for (Account account : accounts) {
                if (account.mSaveLocation != null
                        && byFileName.remove(account.mSaveLocation.getName()) != null) {
                    sorted.add(account);
                }
            }
            accounts.clear();
            accounts.addAll(sorted);
        } catch (Exception error) {
            Log.w("Accounts", "Ignoring unreadable account order index", error);
        }
    }

    public static synchronized void reorder(List<Account> orderedAccounts) throws IOException {
        JSONArray order = new JSONArray();
        if (orderedAccounts != null) {
            for (Account account : orderedAccounts) {
                if (account == null || account.mSaveLocation == null) continue;
                order.put(account.mSaveLocation.getName());
            }
        }

        File orderFile = new File(Tools.DIR_ACCOUNT_NEW, ORDER_FILE_NAME);
        FileUtils.ensureParentDirectory(orderFile);
        try (FileOutputStream output = new FileOutputStream(orderFile, false)) {
            output.write(order.toString().getBytes(StandardCharsets.UTF_8));
            output.getFD().sync();
        }
    }

    private static String getSelectedAccount() {
        return LauncherPreferences.DEFAULT_PREF.getString(PROFILE_PREF_FILE, "");
    }

    public static Account getCurrent() {
        String selectedAccount = getSelectedAccount();
        if (selectedAccount == null || selectedAccount.isEmpty()) return null;
        return loadAccount(new File(Tools.DIR_ACCOUNT_NEW, selectedAccount));
    }

    private static File pickAccountPath() {
        File profilePath;
        do {
            String profileName = UUID.randomUUID().toString();
            profilePath = new File(Tools.DIR_ACCOUNT_NEW, profileName);
        } while (profilePath.exists());
        return profilePath;
    }

    public static Account create(Setter setter) throws IOException {
        Account account = new Account();
        setter.writeAccount(account);
        account.mSaveLocation = pickAccountPath();
        account.save();
        return account;
    }

    public static Account findByStorageKey(String storageKey) throws IOException {
        if (storageKey == null || storageKey.trim().isEmpty()) return null;
        for (Account account : load().accounts) {
            if (storageKey.equals(account.getStorageKey())) return account;
        }
        return null;
    }

    public static void setCurrent(Account account) {
        if (account == null || account.mSaveLocation == null) return;
        LauncherPreferences.DEFAULT_PREF.edit()
                .putString(PROFILE_PREF_FILE, account.mSaveLocation.getName())
                .apply();
    }

    public static void delete(Account account) {
        if (account != null && account.mSaveLocation != null) {
            boolean ignored = account.mSaveLocation.delete();
        }
    }

    public interface Setter {
        void writeAccount(Account account) throws IOException;
    }
}
