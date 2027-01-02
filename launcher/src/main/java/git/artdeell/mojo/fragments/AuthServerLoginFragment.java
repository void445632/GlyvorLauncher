package git.artdeell.mojo.fragments;

import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.AdapterView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import git.artdeell.mojo.R;
import git.artdeell.mojo.Tools;
import git.artdeell.mojo.authenticator.accounts.AuthServer;
import git.artdeell.mojo.authenticator.accounts.AuthServers;

import java.util.List;
import git.artdeell.mojo.extra.ExtraConstants;
import git.artdeell.mojo.extra.ExtraCore;

public class AuthServerLoginFragment extends Fragment {
    public static final String TAG = "AUTH_SERVER_LOGIN_FRAGMENT";

    public AuthServerLoginFragment() {
        super(R.layout.fragment_auth_server_login);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        EditText serverUrl = view.findViewById(R.id.auth_server_url);
        Spinner savedServers = view.findViewById(R.id.auth_server_saved_servers);
        List<AuthServer> servers = AuthServers.load();
        if (servers.isEmpty()) {
            savedServers.setVisibility(View.GONE);
        } else {
            ArrayAdapter<AuthServer> adapter = new ArrayAdapter<>(requireContext(),
                    android.R.layout.simple_spinner_item, servers);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            savedServers.setAdapter(adapter);
            savedServers.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> parent, View item, int position, long id) {
                    AuthServer selected = servers.get(position);
                    if (selected.baseUrl != null) serverUrl.setText(selected.baseUrl);
                }
                @Override public void onNothingSelected(AdapterView<?> parent) {}
            });
        }
        EditText username = view.findViewById(R.id.auth_server_username);
        EditText password = view.findViewById(R.id.auth_server_password);

        view.findViewById(R.id.auth_server_login_button).setOnClickListener(v -> {
            String url = serverUrl.getText().toString().trim();
            String user = username.getText().toString().trim();
            String pass = password.getText().toString();

            if (url.isEmpty() || user.isEmpty() || pass.isEmpty()) {
                Context context = v.getContext();
                Tools.dialog(context, context.getString(R.string.auth_server_missing_title),
                        context.getString(R.string.auth_server_missing_text));
                return;
            }

            Tools.backToMainMenu(requireActivity());
            ExtraCore.setValue(ExtraConstants.AUTH_SERVER_LOGIN_TODO, new String[]{url, user, pass});
        });
    }
}
