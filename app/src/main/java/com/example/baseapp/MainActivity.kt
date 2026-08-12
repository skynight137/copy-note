package com.example.baseapp

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.baseapp.ui.theme.BaseAppTheme
import com.example.baseapp.update.ReleaseInfo
import com.example.baseapp.update.UpdateUiState
import com.example.baseapp.update.UpdateViewModel

class MainActivity : ComponentActivity() {
    private val updateViewModel by viewModels<UpdateViewModel> {
        UpdateViewModel.factory(BuildConfig.VERSION_NAME)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BaseAppTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    BaseAppScreen(
                        currentVersion = BuildConfig.VERSION_NAME,
                        updateState = updateViewModel.state.collectAsState().value,
                        onCheckForUpdates = updateViewModel::checkForUpdate,
                    )
                }
            }
        }
    }
}

@Composable
private fun BaseAppScreen(
    currentVersion: String,
    updateState: UpdateUiState,
    onCheckForUpdates: () -> Unit,
) {
    val context = LocalContext.current
    val checkForUpdatesLabel = stringResource(R.string.check_for_updates)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(PaddingValues(24.dp)),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineLarge,
        )
        Text(
            text = stringResource(R.string.starter_description),
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            text = stringResource(R.string.current_version, currentVersion),
            style = MaterialTheme.typography.labelLarge,
        )
        Button(
            onClick = onCheckForUpdates,
            enabled = updateState !is UpdateUiState.Loading,
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    contentDescription = checkForUpdatesLabel
                },
        ) {
            Text(
                text = if (updateState is UpdateUiState.Loading) {
                    stringResource(R.string.checking_for_updates)
                } else {
                    stringResource(R.string.check_for_updates)
                },
            )
        }
        UpdateStatus(
            state = updateState,
            onDownload = { release ->
                try {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(release.downloadUrl)),
                    )
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(
                        context,
                        R.string.browser_not_found,
                        Toast.LENGTH_LONG,
                    ).show()
                }
            },
            onRetry = onCheckForUpdates,
        )
    }
}

@Composable
private fun UpdateStatus(
    state: UpdateUiState,
    onDownload: (ReleaseInfo) -> Unit,
    onRetry: () -> Unit,
) {
    when (state) {
        UpdateUiState.Idle -> Unit
        UpdateUiState.Loading -> Text(stringResource(R.string.checking_for_updates))
        is UpdateUiState.Current -> Text(
            stringResource(R.string.up_to_date, state.version),
            style = MaterialTheme.typography.bodyLarge,
        )
        is UpdateUiState.Available -> Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    stringResource(R.string.update_available, state.release.version),
                    style = MaterialTheme.typography.titleMedium,
                )
                state.release.description?.takeIf(String::isNotBlank)?.let { description ->
                    Text(description, style = MaterialTheme.typography.bodyMedium)
                }
                Button(onClick = { onDownload(state.release) }) {
                    Text(stringResource(R.string.download_update))
                }
            }
        }
        is UpdateUiState.Error -> Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    stringResource(R.string.update_check_failed),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(state.message, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = onRetry) {
                    Text(stringResource(R.string.retry))
                }
            }
        }
    }
}