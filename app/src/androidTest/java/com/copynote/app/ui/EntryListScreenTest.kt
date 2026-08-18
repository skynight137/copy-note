package com.copynote.app.ui

import android.app.Application
import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.copynote.app.data.BackupImportPreview
import com.copynote.app.data.EntryPersistence
import com.copynote.app.data.FileFormat
import com.copynote.app.model.Entry
import com.copynote.app.update.MetadataFailureKind
import com.copynote.app.update.ReleaseManifest
import com.copynote.app.update.UpdateGateway
import com.copynote.app.update.UpdateResult
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EntryListScreenTest {
    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun emptyStateExplainsHowToStartAndOpensAddDialog() {
        render()

        composeTestRule
            .onNodeWithText("No entries yet. Tap Add to create one or Import to load a file.")
            .assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Add entry").performClick()
        composeTestRule.onNodeWithText("Add entry").assertIsDisplayed()
        composeTestRule.onNodeWithText("Cancel").performClick()
    }

    @Test
    fun seededEntryRendersAccessibleActions() {
        render(
            Entry(
                id = "account",
                user = "5010",
                pass = "secret",
            )
        )

        composeTestRule.onNodeWithText("5010").assertIsDisplayed()
        composeTestRule.onAllNodesWithContentDescription("Reveal password").assertCountEquals(1)
        composeTestRule.onAllNodesWithContentDescription("Copy user").assertCountEquals(1)
        composeTestRule.onAllNodesWithContentDescription("Copy pass").assertCountEquals(1)
        composeTestRule.onAllNodesWithContentDescription("Edit entry").assertCountEquals(1)
        composeTestRule.onAllNodesWithContentDescription("Delete entry").assertCountEquals(1)
        composeTestRule
            .onNodeWithContentDescription("Pin 5010 for quick access")
            .assertIsDisplayed()
    }

    @Test
    fun pinningEntryAddsItToQuickAccessAndUnpinningRemovesIt() {
        render(
            Entry(
                id = "account",
                user = "5010",
                pass = "secret",
            )
        )

        composeTestRule.onNodeWithContentDescription("Pin 5010 for quick access").performClick()
        composeTestRule.onNodeWithText("Quick access (1)").assertIsDisplayed()

        composeTestRule.onNodeWithContentDescription("Unpin 5010 from quick access").performClick()
        composeTestRule.onNodeWithText("Quick access (0)").assertIsDisplayed()
    }

    @Test
    fun importPreviewShowsValidationSummaryAndSafeRowLabels() {
        val viewModel = render()

        viewModel.prepareImport(Uri.parse("content://backup"), FileFormat.YAML, merge = true)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Review backup import").assertIsDisplayed()
        composeTestRule.onNodeWithText("Valid rows: 1  •  Invalid rows: 0").assertIsDisplayed()
        composeTestRule.onNodeWithText("Row 1: import").assertIsDisplayed()
        composeTestRule
            .onNodeWithText("Passwords are never shown in this preview.")
            .assertIsDisplayed()
    }

    @Test
    fun updateFailureShowsRecoveryCopyAndCloseAction() {
        val viewModel =
            render(
                updateGateway =
                    FakeUpdateGateway(
                        UpdateResult.MetadataFailure(
                            message = "Release metadata is invalid.",
                            kind = MetadataFailureKind.MANIFEST,
                        )
                    )
            )

        viewModel.checkForUpdates()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Update unavailable").assertIsDisplayed()
        composeTestRule.onNodeWithText("Release metadata is invalid.").assertIsDisplayed()
        composeTestRule.onNodeWithText("Close").performClick()
        composeTestRule.onAllNodesWithText("Update unavailable").assertCountEquals(0)
    }

    @Test
    fun availableDevelopmentUpdateShowsCompleteVersionComparison() {
        val viewModel =
            render(
                updateGateway =
                    FakeUpdateGateway(
                        UpdateResult.UpdateAvailable(
                            ReleaseManifest(
                                version = "1.0.4-dev.2",
                                description = "Copy Note 1.0.4-dev.2 development release.",
                                downloadUrl = "https://example.test/update.apk",
                                sha256 = "0".repeat(64),
                            )
                        )
                    )
            )

        viewModel.checkForUpdates()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Installed version: 1.0.4-dev.1").assertIsDisplayed()
        composeTestRule.onNodeWithText("Available version: 1.0.4-dev.2").assertIsDisplayed()
        composeTestRule
            .onNodeWithText("Copy Note 1.0.4-dev.2 development release.")
            .assertIsDisplayed()
        composeTestRule.onAllNodesWithText("Version 1.0.4 is available.").assertCountEquals(0)
    }

    @Test
    fun passwordRevealCanBeToggledWithDescriptiveActions() {
        render(
            Entry(
                id = "account",
                user = "5010",
                pass = "secret",
            )
        )

        composeTestRule.onNodeWithText("••••••").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Reveal password").performClick()
        composeTestRule.onNodeWithText("secret").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Hide password").performClick()
        composeTestRule.onNodeWithText("••••••").assertIsDisplayed()
    }

    private fun render(
        vararg entries: Entry,
        updateGateway: UpdateGateway? = null,
    ): EntryListViewModel {
        val application = ApplicationProvider.getApplicationContext<Application>()
        val viewModel =
            EntryListViewModel(
                application = application,
                store = NoopEntryPersistence(entries.toList()),
                dispatcher = kotlinx.coroutines.Dispatchers.Unconfined,
                initialEntries = entries.toList(),
                updateGateway = updateGateway,
            )
        composeTestRule.setContent {
            MaterialTheme { EntryListScreen(viewModel = viewModel) }
        }
        composeTestRule.waitForIdle()
        return viewModel
    }

    @Suppress("DEPRECATION")
    private class NoopEntryPersistence(initialEntries: List<Entry>) : EntryPersistence {
        private var savedEntries = initialEntries

        override fun load(): List<Entry> = savedEntries

        override fun save(entries: List<Entry>) {
            savedEntries = entries
        }

        @Deprecated("Use previewImport followed by save")
        override fun importFrom(uri: Uri, format: FileFormat): List<Entry> = emptyList()

        override fun previewImport(uri: Uri, format: FileFormat): BackupImportPreview =
            BackupImportPreview.fromEntries(
                entries = listOf(Entry(user = "import", pass = "secret")),
                currentCount = savedEntries.size,
            )

        override fun exportTo(uri: Uri, format: FileFormat, entries: List<Entry>) = Unit

        override fun exportDebugLog(uri: Uri, log: String) = Unit
    }

    private class FakeUpdateGateway(private val result: UpdateResult) : UpdateGateway {
        override fun check(): UpdateResult = result

        override fun downloadAndVerify(manifest: ReleaseManifest): UpdateResult = result
    }
}
