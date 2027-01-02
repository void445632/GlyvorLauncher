#!/usr/bin/env python3
"""Pinned integration layer between Glyvor Java account selection and its native engine."""
from pathlib import Path


def once(text: str, old: str, new: str, label: str) -> str:
    count = text.count(old)
    if count != 1:
        raise RuntimeError(f"{label}: expected one source match, found {count}")
    return text.replace(old, new, 1)


def replace_once_or_already(text: str, old: str, new: str, label: str) -> str:
    old_count = text.count(old)
    new_count = text.count(new)
    if old_count == 1 and new_count == 0:
        return once(text, old, new, label)
    if old_count == 0 and new_count == 1:
        return text
    raise RuntimeError(f"{label}: expected exactly one old or new source marker")


def patch_android_logcat_branding(android: str) -> str:
    replacements = (
        (
            "/// The game's console lines in logcat, under the tag `starling`.",
            "/// The game's console lines in logcat, under the tag `GlyvorEngine`.",
            "Brand native-engine Logcat documentation",
        ),
        (
            '    let tag = c"starling";',
            '    let tag = c"GlyvorEngine";',
            "Brand native-engine Android Logcat tag",
        ),
        (
            'log::warn!("Starling: the restart screen\'s colours were not kept: {e}");',
            'log::warn!("Glyvor Engine: the restart screen\'s colours were not kept: {e}");',
            "Brand native-engine restart log message",
        ),
        (
            '"Starling: ADPF {} (uncapped target {target:?} us)",',
            '"Glyvor Engine: ADPF {} (uncapped target {target:?} us)",',
            "Brand native-engine ADPF log message",
        ),
        (
            '"Starling\'s launcher: game folder {}, private files {}",',
            '"Glyvor Engine: game folder {}, private files {}",',
            "Brand native-engine launcher log message",
        ),
        (
            'notes.push(format!("Starling: {name} read as sunrise{rest}")),',
            'notes.push(format!("Glyvor Engine: {name} read as sunrise{rest}")),',
            "Brand native-engine migration note",
        ),
        (
            'notes.push(format!("Starling: {name} could not be copied: {e}")),',
            'notes.push(format!("Glyvor Engine: {name} could not be copied: {e}")),',
            "Brand native-engine migration error note",
        ),
        (
            'notes.push(format!("Starling: {e}"));',
            'notes.push(format!("Glyvor Engine: {e}"));',
            "Brand native-engine migration exception note",
        ),
        (
            '"Starling: {mods} mods of {name} brought to sunrise{rest}"',
            '"Glyvor Engine: {mods} mods of {name} brought to sunrise{rest}"',
            "Brand native-engine migration summary note",
        ),
    )
    for old, new, label in replacements:
        android = replace_once_or_already(android, old, new, label)
    return android


def patch_android_first_frame(android: str) -> str:
    return replace_once_or_already(
        android,
        """        let private = APP
            .get()
            .and_then(AndroidApp::internal_data_path)
            .unwrap_or_else(|| PathBuf::from("/data/local/tmp/sunrise"));
        crate::ha_launcher::acknowledge_play(&private);""",
        """        let private = std::env::var_os("GLYVOR_NATIVE_ENGINE_PRIVATE")
            .map(PathBuf::from)
            .or_else(|| APP.get().and_then(AndroidApp::internal_data_path))
            .unwrap_or_else(|| PathBuf::from("/data/local/tmp/sunrise"));
        crate::ha_launcher::acknowledge_play(&private);""",
        "Acknowledge Play in the instance's private directory",
    )


def patch_android_lib_log_messages(lib: str) -> str:
    return replace_once_or_already(
        lib,
        'log::warn!("Starling: an in-game part did not register: {e}");',
        'log::warn!("Glyvor Engine: an in-game part did not register: {e}");',
        "Brand native-engine library registration log",
    )



def patch_preparer_download_retention(source: Path) -> None:
    """Keep fetched Minecraft files until both prepared-resource outputs are committed."""
    path = source / "crates/sunrise-client/src/preparer.rs"
    text = path.read_text(encoding="utf-8")
    old = """    if !crate::platform::registered()
        || !resources.join("assets/minecraft/sounds.json").is_file()
        || !(root.exists() || root.with_file_name("minecraft.dropped").exists())"""
    new = """    if !crate::platform::registered()
        || !resources.join("sunrise-resources.json").is_file()
        || !resources.join("assets/minecraft/sounds.json").is_file()
        || !(root.exists() || root.with_file_name("minecraft.dropped").exists())"""
    text = replace_once_or_already(
        text, old, new, "Retain source game files until preparation manifest and sounds are ready"
    )
    path.write_text(text, encoding="utf-8")

def patch_rust(source: Path) -> None:
    accounts_path = source / "crates/sunrise-client/src/accounts.rs"
    accounts = accounts_path.read_text(encoding="utf-8")
    # The build script may be run repeatedly in the same worktree. Keep the
    # completed account bridge in place, but still migrate the Rust Logcat tag
    # when an earlier version of this patch already modified the account source.
    if "pub fn queue_external_account(" in accounts:
        android_path = source / "crates/sunrise-client/src/android.rs"
        android = patch_android_logcat_branding(android_path.read_text(encoding="utf-8"))
        android = patch_android_first_frame(android)
        android_path.write_text(android, encoding="utf-8")
        lib_path = source / "crates/sunrise-client/src/android_lib.rs"
        lib = patch_android_lib_log_messages(lib_path.read_text(encoding="utf-8"))
        lib_path.write_text(lib, encoding="utf-8")
        patch_preparer_download_retention(source)
        return
    marker = "/// Where the game's account is: what the account screen shows."
    bridge = r'''
#[derive(Clone)]
struct ExternalAccount {
    provider: String,
    name: String,
    uuid: String,
    access_token: String,
    xuid: Option<String>,
}
static EXTERNAL_PENDING: OnceLock<Mutex<Option<ExternalAccount>>> = OnceLock::new();
static EXTERNAL_ACTIVE: AtomicBool = AtomicBool::new(false);

/// Queue the selected Java account. The access token is held in memory only.
pub fn queue_external_account(
    provider: String, name: String, uuid: String, access_token: String, xuid: Option<String>,
) -> Result<(), String> {
    let name = name.trim().to_owned();
    if name.is_empty() || name.chars().count() > 16 {
        return Err("The selected Minecraft account has an invalid player name.".into());
    }
    match provider.as_str() {
        "local" => {
            if !starling_account::OFFLINE || !starling_account::valid_offline_name(&name) {
                return Err("This build cannot use the selected offline account.".into());
            }
        }
        "microsoft" | "elyby" => {
            if crate::auth::parse_uuid(&uuid).is_none() || access_token.is_empty() {
                return Err("The selected online account has an invalid session.".into());
            }
        }
        _ => return Err("The selected account provider is unsupported.".into()),
    }
    *EXTERNAL_PENDING.get_or_init(|| Mutex::new(None))
        .lock().unwrap_or_else(PoisonError::into_inner) =
        Some(ExternalAccount { provider, name, uuid, access_token, xuid });
    Ok(())
}

/// Import Java metadata into the native engine and install an in-memory Minecraft session.
pub fn apply_external_account() -> Result<bool, String> {
    let pending = EXTERNAL_PENDING.get_or_init(|| Mutex::new(None))
        .lock().unwrap_or_else(PoisonError::into_inner).clone();
    let Some(external) = pending else { return Ok(false); };
    let mut profiles = starling_account::Accounts::load(&dir());

    let (next_state, next_session) = if external.provider == "local" {
        if !starling_account::OFFLINE
            || !starling_account::valid_offline_name(&external.name)
        {
            return Err("The selected offline account is not supported by this build.".into());
        }
        profiles.offline.retain(|name| name != &external.name);
        profiles.offline.push(external.name.clone());
        profiles.selected = None;
        profiles.offline_selected = Some(external.name.clone());
        (State::OfflineProfile(external.name), None)
    } else {
        let provider = match external.provider.as_str() {
            "microsoft" => Provider::Microsoft,
            "elyby" => Provider::Ely,
            _ => return Err("The selected account provider is unsupported.".into()),
        };
        let uuid = crate::auth::parse_uuid(&external.uuid)
            .ok_or("The selected Minecraft account has an invalid UUID.")?;
        let account = Account {
            provider, uuid: format!("{uuid:032x}"), name: external.name.clone(),
            skin: None, cape: None,
        };
        let key = account.key();
        profiles.accounts.retain(|saved| saved.key() != key);
        profiles.accounts.push(account.clone());
        profiles.selected = Some(key);
        profiles.offline_selected = None;
        let mut session = match provider {
            Provider::Microsoft => crate::auth::AuthSession::new(
                &external.name, uuid, &external.access_token,
            ),
            Provider::Ely => crate::auth::AuthSession::ely(
                &external.name, uuid, &external.access_token,
            ),
        };
        session.xuid = external.xuid.clone();
        (State::SignedIn(account), Some(session))
    };

    profiles.save(&dir())?;
    match next_session {
        Some(session) => crate::auth::set_current(session),
        None => crate::auth::clear_current(),
    }
    {
        let mut current = shared();
        current.profiles = Some(profiles);
        current.state = next_state;
    }
    *EXTERNAL_PENDING.get_or_init(|| Mutex::new(None))
        .lock().unwrap_or_else(PoisonError::into_inner) = None;
    EXTERNAL_ACTIVE.store(true, Ordering::Release);
    Ok(true)
}

'''
    accounts = once(accounts, marker, bridge + marker, "Java account bridge")
    accounts = once(
        accounts,
        "pub fn resume() {\n    if profiles().player().is_none() {",
        "pub fn resume() {\n    if EXTERNAL_ACTIVE.load(Ordering::Acquire) {\n        return;\n    }\n    if profiles().player().is_none() {",
        "Java account renewal guard",
    )
    accounts_path.write_text(accounts, encoding="utf-8")

    android_path = source / "crates/sunrise-client/src/android.rs"
    android = android_path.read_text(encoding="utf-8")
    android = patch_android_logcat_branding(android)
    android = patch_android_first_frame(android)
    android = once(
        android,
        """    let private: PathBuf = app
        .internal_data_path()
        .unwrap_or_else(|| PathBuf::from("/data/local/tmp/sunrise"));""",
        """    let private: PathBuf = std::env::var_os("GLYVOR_NATIVE_ENGINE_PRIVATE")
        .map(PathBuf::from)
        .or_else(|| app.internal_data_path())
        .unwrap_or_else(|| PathBuf::from("/data/local/tmp/sunrise"));""",
        "Use the Java-selected private directory for this instance",
    )
    marker = "pub fn apply_display_settings(settings: &sunrise_client::settings::Settings) {"
    helpers = r'''
/// Tell the player why the launcher's account was not used. Never waits: this thread has not
/// started the event loop yet, and the Java UI thread may be waiting for it.
fn report_account_error(error: &str) {
    warn(&format!("Glyvor account hand-off failed: {error}"));
    let _ = with_activity(|env, activity| {
        let message = env.new_string(error)?;
        env.call_method(activity, "accountError", "(Ljava/lang/String;)V", &[
            jni::objects::JValue::Object(&message),
        ]).map(drop)
    });
}

'''
    android = once(android, marker, helpers + marker, "Native startup helper")
    android = once(
        android,
        "    let _ = std::fs::create_dir_all(&private);\n    let mut notes = Vec::new();\n    let folder = game_folder(&private, &mut notes);",
        """    let _ = APP.set(app.clone());
    let _ = std::fs::create_dir_all(&private);
    unsafe {
        std::env::set_var("SUNRISE_PRIVATE", &private);
    }
    // On failure the engine continues to its own account screen.
    if let Err(error) = crate::accounts::apply_external_account() {
        report_account_error(&error);
    }
    let mut notes = Vec::new();
    let folder = game_folder(&private, &mut notes);""",
        "Import Java account before native-engine owner gate",
    )
    android = once(
        android,
        "    let _ = APP.set(app);\n    // Starling: before the settings or the launcher read their start markers.",
        "    // APP is registered before importing the Java account.\n    // Native engine startup: complete account hand-off before reading start markers.",
        "Register Android activity before setup",
    )
    android_path.write_text(android, encoding="utf-8")

    # Install a panic hook before NativeActivity starts its Rust event loop.
    # It writes directly to logcat because the file logger is not ready yet.
    lib_path = source / "crates/sunrise-client/src/android_lib.rs"
    lib = lib_path.read_text(encoding="utf-8")
    lib = patch_android_lib_log_messages(lib)
    panic_hook = r'''/// Install a direct Android logcat panic hook before any native engine startup work.
fn install_startup_panic_hook() {
    std::panic::set_hook(Box::new(|info| {
        let mut message = format!("Glyvor native-engine panic: {info}");
        if let Some(location) = info.location() {
            message.push_str(&format!(" at {}:{}:{}", location.file(), location.line(), location.column()));
        }
        sunrise_client::android::warn(&message);
    }));
}

'''
    if "fn install_startup_panic_hook()" not in lib:
        lib = once(
            lib,
            "/// NativeActivity's entry point (the manifest's `android.app.func_name`):",
            panic_hook + "/// NativeActivity's entry point (the manifest's `android.app.func_name`):",
            "Early Rust panic hook",
        )
    if "    install_startup_panic_hook();" not in lib:
        lib = once(
            lib,
            "    // SAFETY: NativeActivity's own arguments, passed on.\n    unsafe { sunrise_client::android::on_create(activity, saved, saved_size) }",
            "    install_startup_panic_hook();\n    // SAFETY: NativeActivity's own arguments, passed on.\n    unsafe { sunrise_client::android::on_create(activity, saved, saved_size) }",
            "Install panic hook before NativeActivity startup",
        )
    lib_path.write_text(lib, encoding="utf-8")

    lib = lib_path.read_text(encoding="utf-8")
    target = "/// `StarlingActivity.nativeDocumentResult`: the launcher's file picker answered (request 4101)."
    index = lib.find(target)
    if index < 0:
        raise RuntimeError("JNI bridge: nativeDocumentResult export not found")
    jni_bridge = r'''
/// Glyvor's Java-selected account. Credentials enter native memory only, never a file or log.
#[unsafe(no_mangle)]
extern "system" fn Java_io_github_juanluci_starling_StarlingActivity_onAccount(
    mut env: jni::JNIEnv, _class: jni::objects::JClass,
    provider: jni::objects::JString, name: jni::objects::JString,
    uuid: jni::objects::JString, access_token: jni::objects::JString,
    xuid: jni::objects::JString,
) {
    let read = |env: &mut jni::JNIEnv, value: jni::objects::JString| -> Option<String> {
        if value.is_null() { return None; }
        env.get_string(&value).ok().map(String::from)
    };
    let Some(provider) = read(&mut env, provider) else { return; };
    let Some(name) = read(&mut env, name) else { return; };
    let uuid = read(&mut env, uuid).unwrap_or_default();
    let token = read(&mut env, access_token).unwrap_or_default();
    let xuid = read(&mut env, xuid).filter(|value| !value.is_empty());
    if let Err(error) = sunrise_client::accounts::queue_external_account(
        provider, name, uuid, token, xuid,
    ) {
        sunrise_client::android::warn(&format!("Glyvor account hand-off was rejected: {error}"));
    }
}
'''
    lib = lib[:index] + jni_bridge + lib[index:]
    lib_path.write_text(lib, encoding="utf-8")
    patch_preparer_download_retention(source)


def patch_activity(java: Path) -> None:
    path = java / "StarlingActivity.java"
    text = path.read_text(encoding="utf-8")
    # The native library is loaded before this Activity imports the Java-selected account.
    text = once(text,
        "import git.artdeell.mojo.R;\n",
        """import git.artdeell.mojo.R;
import git.artdeell.mojo.authenticator.AuthType;
import git.artdeell.mojo.authenticator.accounts.Account;
import git.artdeell.mojo.authenticator.accounts.Accounts;
""",
        "Native engine activity Java account imports")

    text = once(text,
        "    private static native void onStorage(String folder);",
        """    private static native void onStorage(String folder);
    private static native void onAccount(String provider, String name, String uuid,
            String accessToken, String xuid);""",
        "Java JNI declarations")
    text = once(text,
        "        onStorage(sharedFolder(this));\n        super.onCreate(savedInstanceState);",
        """        onStorage(sharedFolder(this));
        // Read the selected account from Glyvor's Java account store after the native
        // library is loaded. Never place access tokens in Intent extras.
        Account account = Accounts.getCurrent();
        if (account != null) {
            boolean local = account.isLocal();
            String provider = local ? "local"
                    : account.authType == AuthType.ELY_BY ? "elyby" : "microsoft";
            onAccount(provider, account.username,
                    local ? "" : account.profileId,
                    local ? "" : account.accessToken,
                    account.xuid);
        }
        super.onCreate(savedInstanceState);""",
        "Java account hand-off")
    text = once(text,
        """    public void firstFrame() {
        StartupRecovery.shown(this);
        showFirstFrame();
    }""",
        """    public void accountError(String message) {
        runOnUiThread(() -> new AlertDialog.Builder(this)
                .setTitle("Account not loaded")
                .setMessage(message)
                .setPositiveButton(android.R.string.ok, null)
                .show());
    }

    public void firstFrame() {
        StartupRecovery.shown(this);
        showFirstFrame();
    }""",
        "Java progress and retry UI")
    path.write_text(text, encoding="utf-8")
