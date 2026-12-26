package com.splitwiseclone.ui.share

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.splitwiseclone.AppContainer
import com.splitwiseclone.bridge.SplitwiseEngine
import com.splitwiseclone.cloud.FoundGroup
import com.splitwiseclone.cloud.GroupSync
import com.splitwiseclone.cloud.needsName
import com.splitwiseclone.ui.components.AppTextField
import com.splitwiseclone.ui.components.AppTopBar
import com.splitwiseclone.ui.components.AvatarCircle
import com.splitwiseclone.ui.components.BusyIndicator
import com.splitwiseclone.ui.components.ErrorBanner
import com.splitwiseclone.ui.components.ListCard
import com.splitwiseclone.ui.components.ListRow
import com.splitwiseclone.ui.components.PrimaryButton
import com.splitwiseclone.ui.components.RowDivider
import com.splitwiseclone.ui.components.SecondaryButton
import com.splitwiseclone.ui.components.SectionHeader
import com.splitwiseclone.ui.groups.peopleCount
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class JoinGroupUiState(
    val text: String = "",
    val found: FoundGroup? = null,
    /** The member you say you are. */
    val memberId: String? = null,
    /** You are not on the list, so you are added to it. */
    val isNew: Boolean = false,
    val needsName: Boolean = false,
    val name: String = "",
    val isBusy: Boolean = false,
    val errorMessage: String? = null,
) {
    val canJoin: Boolean
        get() = !isBusy && (memberId != null || (isNew && (!needsName || name.isNotBlank())))
}

class JoinGroupViewModel(private val sync: GroupSync, private val engine: SplitwiseEngine) : ViewModel() {

    private val _uiState = MutableStateFlow(JoinGroupUiState())
    val uiState: StateFlow<JoinGroupUiState> = _uiState.asStateFlow()
    private var search: Job? = null

    init {
        loadProfile()
    }

    fun loadProfile() {
        viewModelScope.launch {
            val me = engine.getProfile().getOrNull()
            _uiState.update { it.copy(needsName = me.needsName()) }
        }
    }

    /** Looks the group up as soon as there is a code in the text; no button to press. */
    fun updateText(text: String) {
        _uiState.update { it.copy(text = text, found = null, memberId = null, isNew = false, errorMessage = null) }
        search?.cancel()
        search = viewModelScope.launch {
            if (engine.findShareCode(text).getOrNull() == null) return@launch
            _uiState.update { it.copy(isBusy = true) }
            val result = sync.find(text)
            _uiState.update { state ->
                val found = result?.getOrNull()
                state.copy(
                    isBusy = false,
                    found = found,
                    memberId = found?.preview?.suggestedMemberId,
                    errorMessage = result?.exceptionOrNull()?.let { it.message ?: "Could not look up this code." },
                )
            }
        }
    }

    fun chooseMember(id: String?) {
        _uiState.update { it.copy(memberId = id, isNew = id == null) }
    }

    fun updateName(name: String) {
        _uiState.update { it.copy(name = name) }
    }

    fun join(onJoined: (String) -> Unit) {
        val state = _uiState.value
        val found = state.found ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            sync.join(found, state.memberId, state.name.trim().ifEmpty { null }).fold(
                onSuccess = { onJoined(it.id) },
                onFailure = { err ->
                    _uiState.update { it.copy(isBusy = false, errorMessage = err.message ?: "Could not join the group.") }
                },
            )
        }
    }
}

@Composable
fun JoinGroupScreen(
    container: AppContainer,
    invitation: String? = null,
    onNavigateBack: () -> Unit,
    onOpenGroup: (String) -> Unit,
    onDataChanged: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm: JoinGroupViewModel = viewModel(
        factory = viewModelFactory { initializer { JoinGroupViewModel(container.sync, container.engine) } },
    )
    val state by vm.uiState.collectAsStateWithLifecycle()
    val user by container.sync.user.collectAsStateWithLifecycle()
    var signInError by remember { mutableStateOf<String?>(null) }
    val signIn = rememberSignIn(container.sync) { restored, message ->
        signInError = message
        if (restored != null) {
            onDataChanged()
            vm.loadProfile()
        }
    }
    val preview = state.found?.preview
    // Looking a group up needs an account, so a link waits for that.
    LaunchedEffect(user != null) {
        if (user != null && invitation != null && state.text.isEmpty()) vm.updateText(invitation)
    }

    Scaffold(
        modifier = modifier.imePadding(),
        topBar = { AppTopBar(title = "Join a group", onBack = onNavigateBack) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            ) {
                if (user == null) {
                    item(key = "sign_in") {
                        ListCard {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    text = "Sign in so the others can see it is you, and so your groups " +
                                        "come back if you change phones.",
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                PrimaryButton(
                                    text = "Continue with Google",
                                    onClick = signIn,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                signInError?.let { ErrorBanner(it) }
                            }
                        }
                    }
                    return@LazyColumn
                }
                item(key = "code") {
                    AppTextField(
                        value = state.text,
                        onValueChange = vm::updateText,
                        label = "Paste the invitation or its code",
                        singleLine = false,
                        minLines = 2,
                        onCanvas = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                state.errorMessage?.let { item(key = "error") { ErrorBanner(it, Modifier.padding(top = 12.dp)) } }
                if (preview == null) {
                    if (state.errorMessage != null) {
                        item(key = "again") {
                            SecondaryButton(
                                text = "Try again",
                                onClick = { vm.updateText(state.text) },
                                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                            )
                        }
                    }
                    if (state.text.isBlank()) {
                        item(key = "hint") {
                            Text(
                                text = "Ask someone in the group to open it, tap \"Invite others\" and send you the message.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
                            )
                        }
                    }
                    return@LazyColumn
                }

                item(key = "name") {
                    Text(
                        text = preview.name,
                        style = MaterialTheme.typography.headlineLarge,
                        modifier = Modifier.padding(start = 4.dp, top = 24.dp),
                    )
                    Text(
                        text = if (preview.alreadyJoined) {
                            "You are already in this group."
                        } else {
                            if (preview.members.size == 1) "1 person so far" else peopleCount(preview.members.size)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
                if (preview.alreadyJoined) {
                    item(key = "open") {
                        PrimaryButton(
                            text = "Open group",
                            onClick = { onOpenGroup(preview.groupId) },
                            modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
                        )
                    }
                    return@LazyColumn
                }

                item(key = "who_header") { SectionHeader("Which one is you?") }
                item(key = "who") {
                    ListCard {
                        preview.members.forEach { member ->
                            ListRow(
                                title = member.name,
                                subtitle = "Already joined from a phone".takeIf { member.joined },
                                onClick = { vm.chooseMember(member.id) },
                                leading = { AvatarCircle(member.name, member.avatarColor) },
                                trailing = { RadioButton(selected = state.memberId == member.id, onClick = null) },
                            )
                            RowDivider()
                        }
                        ListRow(
                            title = "I am not on the list",
                            subtitle = "Adds you to the group",
                            onClick = { vm.chooseMember(null) },
                            trailing = { RadioButton(selected = state.isNew, onClick = null) },
                        )
                    }
                }
                if (state.isNew && state.needsName) {
                    item(key = "your_name") {
                        AppTextField(
                            value = state.name,
                            onValueChange = vm::updateName,
                            label = "Your name",
                            onCanvas = true,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        )
                    }
                }
                item(key = "join") {
                    PrimaryButton(
                        text = "Join group",
                        enabled = state.canJoin,
                        onClick = {
                            vm.join { groupId ->
                                onDataChanged()
                                onOpenGroup(groupId)
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
                    )
                }
            }
            if (state.isBusy) BusyIndicator()
        }
    }
}
