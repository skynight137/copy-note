package com.copynote.app.ui

import android.app.Application
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.copynote.app.data.BackupImportPreview
import com.copynote.app.data.EntryPersistence
import com.copynote.app.data.FileFormat
import com.copynote.app.model.Entry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EntryListScreenTest {
    @get:Rule val composeTestRule = createComposeRule()

    @Test
    fun emptyStateExplainsHowToStartAndOpensAddDialog() {
        render()

        composeTestRule.onNodeWithText("Copy Note").assertIsDisplayed()
        composeTestRule.onNodeWithText("No accounts saved yet").assertIsDisplayed()
        composeTestRule.onNodeWithText("Add account").performClick()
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
    fun entryActionsRemainVisibleOnNarrowScreens() {
        renderAtWidth(
            width = 320.dp,
            Entry(
                id = "account",
                user = "5010",
                pass = "secret",
            ),
        )

        listOf(
                "Reveal password",
                "Copy user",
                "Copy pass",
                "Edit entry",
                "Delete entry",
                "Pin 5010 for quick access",
            )
            .forEach { contentDescription ->
                composeTestRule.onNodeWithContentDescription(contentDescription).assertIsDisplayed()
            }
    }

    @Test
    fun moreActionsMenuOffersTheManualReleasePage() {
        render()

        composeTestRule.onNodeWithContentDescription("More actions").performClick()

        composeTestRule.onNodeWithText("Open release page").assertIsDisplayed()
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
    fun repeatedQuickAccessOpenKeepsTheTargetVisible() {
        val targetUser = "account-070@example.test"
        val entries =
            (0 until 75).map { index ->
                Entry(
                    id = "account-$index",
                    user = "account-%03d@example.test".format(index),
                    pass = "password-$index",
                    pinned = index == 70,
                )
            }
        render(*entries.toTypedArray())

        composeTestRule.onNodeWithContentDescription("Open $targetUser").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(targetUser).assertIsDisplayed()
        composeTestRule.onNodeWithText("account-000@example.test").performScrollTo()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(targetUser).assertDoesNotExist()

        composeTestRule.onNodeWithContentDescription("Open $targetUser").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(targetUser).assertIsDisplayed()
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

    private fun render(vararg entries: Entry): EntryListViewModel {
        return renderWithWidth(width = null, *entries)
    }

    private fun renderAtWidth(width: Dp, vararg entries: Entry): EntryListViewModel {
        return renderWithWidth(width, *entries)
    }

    private fun renderWithWidth(width: Dp?, vararg entries: Entry): EntryListViewModel {
        val application = ApplicationProvider.getApplicationContext<Application>()
        val viewModel =
            EntryListViewModel(
                application = application,
                store = NoopEntryPersistence(entries.toList()),
                dispatcher = kotlinx.coroutines.Dispatchers.Unconfined,
                initialEntries = entries.toList(),
            )
        composeTestRule.setContent {
            MaterialTheme {
                if (width == null) {
                    EntryListScreen(viewModel = viewModel)
                } else {
                    Box(Modifier.width(width)) { EntryListScreen(viewModel = viewModel) }
                }
            }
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
}
