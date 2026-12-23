package com.mokidor.atelierp.ui.library

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.mokidor.atelierp.domain.model.DuplicateMatch
import com.mokidor.atelierp.domain.model.DuplicateResolutionAction
import com.mokidor.atelierp.domain.model.LoraSpec
import com.mokidor.atelierp.domain.model.ParsedMetadata
import com.mokidor.atelierp.domain.model.PromptEntry
import com.mokidor.atelierp.domain.model.PromptImage
import com.mokidor.atelierp.domain.model.PromptResource
import com.mokidor.atelierp.domain.parser.MetaResourceExtractor
import com.mokidor.atelierp.ui.theme.AtelierPMonoTextStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

@Serializable
private data class EditableLoraRow(
    val uid: String = UUID.randomUUID().toString(),
    val name: String = "",
    val strengthModelText: String = "1.0",
    val strengthClipText: String = "1.0",
)

private val editorSaveableJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

private val StringStateListSaver: Saver<SnapshotStateList<String>, Any> = listSaver(
    save = { it.toList() },
    restore = { restored ->
        mutableStateListOf<String>().apply { addAll(restored) }
    },
)

private val EditableLoraRowListSaver: Saver<SnapshotStateList<EditableLoraRow>, String> = Saver(
    save = { list ->
        runCatching {
            editorSaveableJson.encodeToString(
                ListSerializer(EditableLoraRow.serializer()),
                list.toList(),
            )
        }.getOrDefault("[]")
    },
    restore = { rawJson ->
        val decoded = runCatching {
            editorSaveableJson.decodeFromString(
                ListSerializer(EditableLoraRow.serializer()),
                rawJson,
            )
        }.getOrDefault(emptyList())
        mutableStateListOf<EditableLoraRow>().apply { addAll(decoded) }
    },
)

private const val MAX_SAVEABLE_RESOURCES_JSON_CHARS = 32_768

private val PromptResourceListSaver: Saver<List<PromptResource>?, String> = Saver(
    save = { list ->
        if (list == null) {
            null
        } else {
            val encoded = runCatching {
                editorSaveableJson.encodeToString(
                    ListSerializer(PromptResource.serializer()),
                    list,
                )
            }.getOrNull()
            encoded?.takeIf { it.length <= MAX_SAVEABLE_RESOURCES_JSON_CHARS }
        }
    },
    restore = { rawJson ->
        runCatching {
            editorSaveableJson.decodeFromString(
                ListSerializer(PromptResource.serializer()),
                rawJson,
            )
        }.getOrNull()
    },
)

private data class SizePreset(
    val label: String,
    val width: Int,
    val height: Int,
)

private val ASPECT_SIZE_PRESETS = listOf(
    SizePreset("1:1 (1024×1024)", 1024, 1024),
    SizePreset("2:3 (832×1216)", 832, 1216),
    SizePreset("3:2 (1216×832)", 1216, 832),
    SizePreset("2:3 高清 (1024×1536)", 1024, 1536),
    SizePreset("9:16 (768×1344)", 768, 1344),
    SizePreset("16:9 (1344×768)", 1344, 768),
)

private val COMMON_SAMPLERS = listOf(
    "euler",
    "euler_ancestral",
    "dpmpp_2m",
    "dpmpp_2m_sde",
    "dpmpp_sde",
    "res_multistep",
    "uni_pc",
)

private val COMMON_SCHEDULERS = listOf(
    "normal",
    "karras",
    "simple",
    "sgm_uniform",
    "beta",
    "ddim_uniform",
)

private const val MAX_PNG_METADATA_READ_BYTES = 32 * 1024 * 1024 // 32 MiB guard

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PromptEditorScreen(
    promptId: String?,
    viewModel: LibraryViewModel,
    prefill: PromptEditorPrefill? = null,
    onNavigateBack: () -> Unit,
    onSaved: (savedPromptId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val libraryUiState by viewModel.uiState.collectAsStateWithLifecycle()

    val isEditMode = !promptId.isNullOrBlank()
    var isInitialized by rememberSaveable(promptId) { mutableStateOf(!isEditMode) }
    var hasRehydratedNonSaveables by remember(promptId) { mutableStateOf(!isEditMode) }
    var hasScannedPrefill by rememberSaveable(promptId) { mutableStateOf(false) }
    var existingEntry by remember(promptId) { mutableStateOf<PromptEntry?>(null) }

    // Observe live existing images when in Edit mode
    val existingPromptState by remember(promptId, viewModel) {
        if (!promptId.isNullOrBlank()) {
            viewModel.observePrompt(promptId)
        } else {
            kotlinx.coroutines.flow.flowOf(null)
        }
    }.collectAsStateWithLifecycle(initialValue = null)

    // Editable form state — persisted across rotation / fold / theme switches via rememberSaveable
    var title by rememberSaveable(promptId) { mutableStateOf(prefill?.title.orEmpty()) }
    var positivePrompt by rememberSaveable(promptId) { mutableStateOf(prefill?.positivePrompt.orEmpty()) }
    var negativePrompt by rememberSaveable(promptId) { mutableStateOf(prefill?.negativePrompt.orEmpty()) }
    val tags = rememberSaveable(promptId, saver = StringStateListSaver) {
        mutableStateListOf<String>().apply {
            addAll(LibraryViewModel.normalizeTags(prefill?.tags.orEmpty()))
        }
    }
    var tagInput by rememberSaveable(promptId) { mutableStateOf("") }
    var baseModel by rememberSaveable(promptId) { mutableStateOf(prefill?.baseModel.orEmpty()) }
    val loraRows = rememberSaveable(promptId, saver = EditableLoraRowListSaver) {
        mutableStateListOf<EditableLoraRow>().apply {
            prefill?.loras.orEmpty().forEach { lora ->
                add(
                    EditableLoraRow(
                        name = lora.name,
                        strengthModelText = formatCleanFloat(lora.strengthModel),
                        strengthClipText = formatCleanFloat(lora.strengthClip),
                    ),
                )
            }
        }
    }
    var seed by rememberSaveable(promptId) { mutableStateOf(prefill?.seed.orEmpty()) }
    var stepsText by rememberSaveable(promptId) { mutableStateOf(prefill?.steps?.toString().orEmpty()) }
    var cfgText by rememberSaveable(promptId) { mutableStateOf(prefill?.cfg?.let(::formatCleanNumber).orEmpty()) }
    var sampler by rememberSaveable(promptId) { mutableStateOf(prefill?.sampler.orEmpty()) }
    var scheduler by rememberSaveable(promptId) { mutableStateOf(prefill?.scheduler.orEmpty()) }
    var widthText by rememberSaveable(promptId) { mutableStateOf(prefill?.width?.toString().orEmpty()) }
    var heightText by rememberSaveable(promptId) { mutableStateOf(prefill?.height?.toString().orEmpty()) }
    var sourceUrl by rememberSaveable(promptId) { mutableStateOf(prefill?.sourceUrl.orEmpty()) }
    var notes by rememberSaveable(promptId) { mutableStateOf(prefill?.notes.orEmpty()) }
    // Keep large workflow JSON payloads in memory only (never in Android's 1 MB onSaveInstanceState Bundle).
    // Edit mode cleanly re-hydrates them from DB / existingPromptState after process recreation.
    var workflowApiJson by remember(promptId) { mutableStateOf(prefill?.workflowApiJson) }
    var workflowUiJson by remember(promptId) { mutableStateOf(prefill?.workflowUiJson) }
    var resources by rememberSaveable(promptId, stateSaver = PromptResourceListSaver) {
        mutableStateOf<List<PromptResource>?>(
            if (isEditMode) prefill?.resources else prefill?.resources.orEmpty(),
        )
    }
    var isNsfw by rememberSaveable(promptId) { mutableStateOf(prefill?.isNsfw ?: false) }

    val pendingImageUris = rememberSaveable(promptId, saver = StringStateListSaver) {
        mutableStateListOf<String>().apply {
            addAll(prefill?.pendingImageUris.orEmpty())
        }
    }
    var detectedPngMetadata by remember { mutableStateOf<ParsedMetadata?>(null) }
    var isScanningPng by remember { mutableStateOf(false) }
    var showParseDialog by remember { mutableStateOf(false) }
    var pendingDuplicateMatch by remember { mutableStateOf<DuplicateMatch?>(null) }
    var pendingDuplicateEntry by remember { mutableStateOf<PromptEntry?>(null) }
    var isCheckingDuplicate by remember { mutableStateOf(false) }

    fun applyParsedMetadata(meta: ParsedMetadata, overwriteExisting: Boolean) {
        if (overwriteExisting || positivePrompt.isBlank()) {
            if (meta.positivePrompt.isNotBlank()) positivePrompt = meta.positivePrompt
        }
        if (overwriteExisting || negativePrompt.isBlank()) {
            if (meta.negativePrompt.isNotBlank()) negativePrompt = meta.negativePrompt
        }
        if (overwriteExisting || baseModel.isBlank()) {
            if (meta.baseModel.isNotBlank()) baseModel = meta.baseModel
        }
        if (overwriteExisting || seed.isBlank()) {
            if (meta.seed.isNotBlank()) seed = meta.seed
        }
        if (overwriteExisting || stepsText.isBlank()) {
            meta.steps?.let { stepsText = it.toString() }
        }
        if (overwriteExisting || cfgText.isBlank()) {
            meta.cfg?.let { cfgText = formatCleanNumber(it) }
        }
        if (overwriteExisting || sampler.isBlank()) {
            if (meta.sampler.isNotBlank()) sampler = meta.sampler
        }
        if (overwriteExisting || scheduler.isBlank()) {
            if (meta.scheduler.isNotBlank()) scheduler = meta.scheduler
        }
        if (overwriteExisting || widthText.isBlank()) {
            meta.width?.let { widthText = it.toString() }
        }
        if (overwriteExisting || heightText.isBlank()) {
            meta.height?.let { heightText = it.toString() }
        }
        if (meta.loras.isNotEmpty() && (overwriteExisting || loraRows.isEmpty())) {
            loraRows.clear()
            meta.loras.forEach { lora ->
                loraRows.add(
                    EditableLoraRow(
                        name = lora.name,
                        strengthModelText = formatCleanFloat(lora.strengthModel),
                        strengthClipText = formatCleanFloat(lora.strengthClip),
                    ),
                )
            }
        }
        if (!meta.workflowApiJson.isNullOrBlank() && (overwriteExisting || workflowApiJson.isNullOrBlank())) {
            workflowApiJson = meta.workflowApiJson
        }
        if (!meta.workflowUiJson.isNullOrBlank() && (overwriteExisting || workflowUiJson.isNullOrBlank())) {
            workflowUiJson = meta.workflowUiJson
        }
        if (meta.resources.isNotEmpty()) {
            val currentResources = resources.orEmpty()
            resources = if (overwriteExisting) {
                MetaResourceExtractor.mergeResources(meta.resources + currentResources)
            } else {
                MetaResourceExtractor.mergeResources(currentResources + meta.resources)
            }
        }
        if (title.isBlank() && meta.positivePrompt.isNotBlank()) {
            LibraryViewModel.deriveTitleFromText(meta.positivePrompt)?.let { title = it }
        }
    }

    fun scanPngMetadataFromUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            isScanningPng = true
            val found = withContext(Dispatchers.IO) {
                var result: ParsedMetadata? = null
                for (uri in uris) {
                    val bytes = readUriBytesBounded(context, uri, MAX_PNG_METADATA_READ_BYTES)
                        ?: continue
                    val parsed = viewModel.parsePngBytes(bytes)
                    if (parsed != null && !parsed.isEmpty) {
                        result = parsed
                        break
                    }
                }
                result
            }
            isScanningPng = false
            if (found != null) {
                detectedPngMetadata = found
                val hasWorkflow = !found.workflowApiJson.isNullOrBlank() || !found.workflowUiJson.isNullOrBlank()
                val msg = when {
                    hasWorkflow && found.resources.isNotEmpty() ->
                        "检测到 PNG 原图工作流与 ${found.resources.size} 个资源，可一键填入"
                    hasWorkflow ->
                        "检测到 PNG 原图自带工作流与参数，可一键填入表单"
                    else ->
                        "检测到 PNG 生成参数，可一键填入表单"
                }
                viewModel.showMessage(msg)
            }
        }
    }

    // Load existing prompt metadata in Edit mode; only populate editable fields on first load so
    // unsaved drafts restored via rememberSaveable survive rotation / theme switches intact.
    // Non-saveable large fields (workflowApiJson, workflowUiJson, and oversized resources) are
    // re-hydrated cleanly from DB without overwriting user edits after process recreation.
    LaunchedEffect(promptId) {
        if (!promptId.isNullOrBlank()) {
            val loaded = viewModel.loadPrompt(promptId)
            if (loaded != null) {
                val p = loaded.prompt
                existingEntry = p
                if (!isInitialized) {
                    title = p.title
                    positivePrompt = p.positivePrompt
                    negativePrompt = p.negativePrompt
                    tags.clear()
                    tags.addAll(LibraryViewModel.normalizeTags(p.tags))
                    baseModel = p.baseModel
                    loraRows.clear()
                    p.loras.forEach { lora ->
                        loraRows.add(
                            EditableLoraRow(
                                name = lora.name,
                                strengthModelText = formatCleanFloat(lora.strengthModel),
                                strengthClipText = formatCleanFloat(lora.strengthClip),
                            ),
                        )
                    }
                    seed = p.seed
                    stepsText = p.steps?.toString().orEmpty()
                    cfgText = p.cfg?.let(::formatCleanNumber).orEmpty()
                    sampler = p.sampler
                    scheduler = p.scheduler
                    widthText = p.width?.toString().orEmpty()
                    heightText = p.height?.toString().orEmpty()
                    sourceUrl = p.sourceUrl
                    notes = p.notes
                    workflowApiJson = p.workflowApiJson
                    workflowUiJson = p.workflowUiJson
                    resources = p.resources
                    isNsfw = p.isNsfw
                } else if (!hasRehydratedNonSaveables) {
                    if (workflowApiJson == null) workflowApiJson = p.workflowApiJson
                    if (workflowUiJson == null) workflowUiJson = p.workflowUiJson
                    if (resources == null) resources = p.resources
                }
            }
            hasRehydratedNonSaveables = true
            isInitialized = true
        }
    }

    // Re-hydrate non-saveable large fields immediately from live existingPromptState after process
    // recreation in Edit mode, leaving all user-edited saveable form fields untouched.
    LaunchedEffect(existingPromptState?.prompt, isInitialized) {
        val persisted = existingPromptState?.prompt ?: return@LaunchedEffect
        if (existingEntry == null) {
            existingEntry = persisted
        }
        if (isEditMode && isInitialized && !hasRehydratedNonSaveables) {
            if (workflowApiJson == null) workflowApiJson = persisted.workflowApiJson
            if (workflowUiJson == null) workflowUiJson = persisted.workflowUiJson
            if (resources == null) resources = persisted.resources
            hasRehydratedNonSaveables = true
        }
    }

    // Auto-scan prefilled pending images once on initial create
    LaunchedEffect(prefill) {
        val uris = prefill?.pendingImageUris.orEmpty()
        if (uris.isNotEmpty() && !isEditMode && !hasScannedPrefill) {
            hasScannedPrefill = true
            scanPngMetadataFromUris(uris.map { Uri.parse(it) })
        }
    }

    LaunchedEffect(libraryUiState.userMessage) {
        val msg = libraryUiState.userMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearMessage()
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(),
    ) { pickedUris ->
        if (pickedUris.isNotEmpty()) {
            val newlyAdded = mutableListOf<Uri>()
            for (uri in pickedUris) {
                val uriStr = uri.toString()
                if (uriStr !in pendingImageUris) {
                    pendingImageUris.add(uriStr)
                    newlyAdded.add(uri)
                }
            }
            if (newlyAdded.isNotEmpty()) {
                scanPngMetadataFromUris(newlyAdded)
            }
        }
    }

    fun commitTagTokens(rawInput: String) {
        val pieces = rawInput.split(',', '，', '\n', ' ', '\t')
        var changed = false
        for (piece in pieces) {
            val cleaned = piece.trim().removePrefix("#").trim()
            if (cleaned.isNotEmpty() && tags.none { it.equals(cleaned, ignoreCase = true) }) {
                tags.add(cleaned)
                changed = true
            }
        }
        if (changed || rawInput.isBlank()) {
            tagInput = ""
        }
    }

    fun performSave() {
        if (tagInput.isNotBlank()) {
            commitTagTokens(tagInput)
        }

        val existingImageCount = existingPromptState?.images?.size ?: 0
        if (title.isBlank() &&
            positivePrompt.isBlank() &&
            pendingImageUris.isEmpty() &&
            existingImageCount == 0
        ) {
            viewModel.showMessage("请至少填写标题、正向提示词或添加一张图片")
            return
        }

        val parsedLoras = loraRows.mapNotNull { row ->
            val name = row.name.trim()
            if (name.isEmpty()) return@mapNotNull null
            val mWeight = row.strengthModelText.trim().toFloatOrNull()?.takeIf { it.isFinite() } ?: 1.0f
            val cWeight = row.strengthClipText.trim().toFloatOrNull()?.takeIf { it.isFinite() } ?: mWeight
            LoraSpec(name = name, strengthModel = mWeight, strengthClip = cWeight)
        }

        val base = existingEntry ?: existingPromptState?.prompt
        val resolvedWorkflowApiJson = workflowApiJson ?: if (isEditMode && !hasRehydratedNonSaveables) {
            base?.workflowApiJson
        } else {
            null
        }
        val resolvedWorkflowUiJson = workflowUiJson ?: if (isEditMode && !hasRehydratedNonSaveables) {
            base?.workflowUiJson
        } else {
            null
        }
        val resolvedResources = resources ?: if (isEditMode) {
            base?.resources.orEmpty()
        } else {
            emptyList()
        }
        val entry = PromptEntry(
            id = base?.id ?: promptId.orEmpty(),
            title = title.trim(),
            positivePrompt = positivePrompt.trim(),
            negativePrompt = negativePrompt.trim(),
            tags = LibraryViewModel.normalizeTags(tags.toList()),
            baseModel = baseModel.trim(),
            loras = parsedLoras,
            seed = seed.trim(),
            steps = stepsText.trim().toIntOrNull(),
            cfg = cfgText.trim().toDoubleOrNull()?.takeIf { it.isFinite() },
            sampler = sampler.trim(),
            scheduler = scheduler.trim(),
            width = widthText.trim().toIntOrNull(),
            height = heightText.trim().toIntOrNull(),
            sourceUrl = sourceUrl.trim(),
            notes = notes.trim(),
            coverImageId = existingPromptState?.prompt?.coverImageId ?: base?.coverImageId,
            createdAt = base?.createdAt ?: existingPromptState?.prompt?.createdAt ?: 0L,
            updatedAt = System.currentTimeMillis(),
            workflowApiJson = resolvedWorkflowApiJson?.takeIf { it.isNotBlank() },
            workflowUiJson = resolvedWorkflowUiJson?.takeIf { it.isNotBlank() },
            resources = resolvedResources,
            isNsfw = isNsfw,
        )

        if (!isEditMode) {
            scope.launch {
                isCheckingDuplicate = true
                val match = viewModel.checkDuplicateBeforeSave(entry = entry, excludeId = null)
                isCheckingDuplicate = false
                if (match != null) {
                    pendingDuplicateMatch = match
                    pendingDuplicateEntry = entry
                } else {
                    viewModel.savePromptWithNewImages(
                        entry = entry,
                        newImageUriStrings = pendingImageUris.toList(),
                        onSaved = onSaved,
                    )
                }
            }
        } else {
            viewModel.savePromptWithNewImages(
                entry = entry,
                newImageUriStrings = pendingImageUris.toList(),
                onSaved = onSaved,
            )
        }
    }

    val isSavingOrChecking = libraryUiState.isBusy || isCheckingDuplicate
    val isReadyToSave = isInitialized && (!isEditMode || hasRehydratedNonSaveables)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                },
                title = {
                    Text(
                        text = if (isEditMode) "编辑提示词" else "新建提示词",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = {
                    TextButton(
                        onClick = { showParseDialog = true },
                        enabled = !isSavingOrChecking,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoFixHigh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("一键解析")
                    }
                    Button(
                        onClick = ::performSave,
                        enabled = isReadyToSave && !isSavingOrChecking,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        if (isSavingOrChecking) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Save,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("保存")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { innerPadding ->
        if (!isInitialized) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
        } else {
            val scrollState = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .imePadding()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Quick banner: Paste parameter text parse shortcut
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .clickable { showParseDialog = true },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoFixHigh,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "粘贴参数一键解析",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Text(
                                text = "支持粘贴 A1111 / Civitai 参数文本，自动拆分正负提示词、模型、Seed 与 LoRA",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                            )
                        }
                    }
                }

                // Multi-Image Attachment Strip + PNG Metadata Autofill
                EditorSectionCard(title = "关联图片（支持 PNG 参数自动识别）") {
                    EditorImageAttachmentStrip(
                        existingImages = existingPromptState?.images.orEmpty(),
                        coverImageId = existingPromptState?.coverImage?.id,
                        pendingImageUris = pendingImageUris,
                        isScanningPng = isScanningPng,
                        onPickImages = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        onRemovePendingUri = { uriStr -> pendingImageUris.remove(uriStr) },
                        onScanSinglePendingUri = { uriStr ->
                            scanPngMetadataFromUris(listOf(Uri.parse(uriStr)))
                        },
                        onDeleteExistingImage = { image ->
                            viewModel.deleteImage(image)
                        },
                    )

                    detectedPngMetadata?.let { parsed ->
                        Spacer(modifier = Modifier.height(8.dp))
                        PngMetadataAutofillBanner(
                            metadata = parsed,
                            onApplyOverwrite = {
                                applyParsedMetadata(parsed, overwriteExisting = true)
                                detectedPngMetadata = null
                                viewModel.showMessage("已从 PNG 自动填入全部识别参数与工作流")
                            },
                            onApplyEmptyOnly = {
                                applyParsedMetadata(parsed, overwriteExisting = false)
                                detectedPngMetadata = null
                                viewModel.showMessage("已将 PNG 参数填充到空白字段")
                            },
                            onDismiss = { detectedPngMetadata = null },
                        )
                    }

                    val currentResources = resources.orEmpty()
                    val hasStoredWorkflow = !workflowApiJson.isNullOrBlank() || !workflowUiJson.isNullOrBlank()
                    if (hasStoredWorkflow || currentResources.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AccountTree,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(16.dp),
                                )
                                val statusItems = buildList {
                                    if (!workflowApiJson.isNullOrBlank()) add("API 工作流")
                                    if (!workflowUiJson.isNullOrBlank()) add("UI 工作流")
                                    if (currentResources.isNotEmpty()) add("${currentResources.size} 个关联资源")
                                }
                                Text(
                                    text = "已保留：${statusItems.joinToString(" · ")}（保存时自动保留）",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    }
                }

                // Core Prompt Fields
                EditorSectionCard(title = "基础信息与提示词") {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("标题") },
                        placeholder = { Text("留空将根据正向提示词自动生成标题") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = positivePrompt,
                        onValueChange = { positivePrompt = it },
                        label = { Text("正向提示词 (Positive Prompt)") },
                        placeholder = { Text("输入主体、光影、画风、构图等正向描述…") },
                        textStyle = AtelierPMonoTextStyle,
                        minLines = 4,
                        maxLines = 10,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = negativePrompt,
                        onValueChange = { negativePrompt = it },
                        label = { Text("负向提示词 (Negative Prompt)") },
                        placeholder = { Text("可选：需要避免的元素或瑕疵描述…") },
                        textStyle = AtelierPMonoTextStyle,
                        minLines = 2,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // Tags Section with Auto-Dedupe & Existing Library Quick-Pick
                EditorSectionCard(title = "标签 Tags") {
                    if (tags.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            tags.forEach { tag ->
                                InputChip(
                                    selected = true,
                                    onClick = { tags.remove(tag) },
                                    label = { Text("#$tag") },
                                    trailingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "移除标签 $tag",
                                            modifier = Modifier.size(15.dp),
                                        )
                                    },
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = tagInput,
                        onValueChange = { incoming ->
                            if (incoming.any { it == ',' || it == '，' || it == '\n' || it == ' ' }) {
                                commitTagTokens(incoming)
                            } else {
                                tagInput = incoming
                            }
                        },
                        label = { Text("添加标签") },
                        placeholder = { Text("输入后按逗号、空格或回车确认，自动去重") },
                        singleLine = true,
                        trailingIcon = if (tagInput.isNotBlank()) {
                            {
                                IconButton(onClick = { commitTagTokens(tagInput) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "添加标签",
                                    )
                                }
                            }
                        } else {
                            null
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(
                            onDone = { commitTagTokens(tagInput) },
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    val suggestedTags = remember(libraryUiState.allTags, tags.toList()) {
                        libraryUiState.allTags.filter { candidate ->
                            tags.none { it.equals(candidate, ignoreCase = true) }
                        }
                    }
                    if (suggestedTags.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "快捷选用已有标签",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                items(suggestedTags, key = { "suggest_tag_$it" }) { existingTag ->
                                    SuggestionChip(
                                        onClick = { commitTagTokens(existingTag) },
                                        label = { Text("+ #$existingTag") },
                                    )
                                }
                            }
                        }
                    }
                }

                // Base Model & Multi-LoRA
                EditorSectionCard(title = "底模与 LoRA") {
                    OutlinedTextField(
                        value = baseModel,
                        onValueChange = { baseModel = it },
                        label = { Text("底模 (Base Model / Checkpoint / UNET)") },
                        placeholder = { Text("例如：checkpoint 或 diffusion 模型名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    val modelSuggestions = remember(libraryUiState.allBaseModels, baseModel) {
                        val filter = baseModel.trim()
                        libraryUiState.allBaseModels
                            .filter { candidate ->
                                !candidate.equals(filter, ignoreCase = true) &&
                                    (filter.isEmpty() || candidate.contains(filter, ignoreCase = true))
                            }
                            .take(10)
                    }
                    if (modelSuggestions.isNotEmpty()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            items(modelSuggestions, key = { "suggest_model_$it" }) { suggestion ->
                                SuggestionChip(
                                    onClick = { baseModel = suggestion },
                                    label = {
                                        Text(
                                            text = suggestion,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "LoRA 列表 (${loraRows.size})",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        FilledTonalButton(
                            onClick = { loraRows.add(EditableLoraRow()) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("添加 LoRA")
                        }
                    }

                    if (loraRows.isEmpty()) {
                        Text(
                            text = "尚未添加 LoRA，可点击上方按钮添加多个 LoRA 及各自权重。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            loraRows.forEachIndexed { index, row ->
                                Surface(
                                    shape = MaterialTheme.shapes.small,
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    border = BorderStroke(
                                        1.dp,
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            OutlinedTextField(
                                                value = row.name,
                                                onValueChange = { updated ->
                                                    loraRows[index] = row.copy(name = updated)
                                                },
                                                label = { Text("LoRA #${index + 1} 名称") },
                                                singleLine = true,
                                                modifier = Modifier.weight(1f),
                                            )
                                            IconButton(
                                                onClick = { loraRows.removeAt(index) },
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.DeleteOutline,
                                                    contentDescription = "删除此 LoRA",
                                                    tint = MaterialTheme.colorScheme.error,
                                                )
                                            }
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            OutlinedTextField(
                                                value = row.strengthModelText,
                                                onValueChange = { updated ->
                                                    loraRows[index] = row.copy(strengthModelText = updated)
                                                },
                                                label = { Text("Model 权重") },
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(
                                                    keyboardType = KeyboardType.Decimal,
                                                ),
                                                modifier = Modifier.weight(1f),
                                            )
                                            OutlinedTextField(
                                                value = row.strengthClipText,
                                                onValueChange = { updated ->
                                                    loraRows[index] = row.copy(strengthClipText = updated)
                                                },
                                                label = { Text("CLIP 权重") },
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(
                                                    keyboardType = KeyboardType.Decimal,
                                                ),
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Sampling & Resolution Parameters
                EditorSectionCard(title = "采样与画幅参数") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = seed,
                            onValueChange = { incoming ->
                                // Preserve exact arbitrary-length seed string without Long truncation
                                seed = incoming.filter { it.isDigit() || it == '-' }
                            },
                            label = { Text("种子 Seed (支持 64 位整数)") },
                            placeholder = { Text("留空或 -1 表示随机") },
                            textStyle = AtelierPMonoTextStyle,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        FilledTonalButton(
                            onClick = { seed = viewModel.generateRandomSeed() },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Casino,
                                contentDescription = "生成随机 64 位种子",
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("随机")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedTextField(
                            value = stepsText,
                            onValueChange = { stepsText = it.filter { ch -> ch.isDigit() } },
                            label = { Text("步数 Steps") },
                            placeholder = { Text("如 20") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = cfgText,
                            onValueChange = { incoming ->
                                cfgText = incoming.filter { it.isDigit() || it == '.' }
                            },
                            label = { Text("CFG") },
                            placeholder = { Text("如 7.0 / 1.0") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                        )
                    }

                    OutlinedTextField(
                        value = sampler,
                        onValueChange = { sampler = it },
                        label = { Text("采样器 Sampler") },
                        placeholder = { Text("如 euler / dpmpp_2m / res_multistep") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        items(COMMON_SAMPLERS, key = { "sampler_$it" }) { item ->
                            SuggestionChip(
                                onClick = { sampler = item },
                                label = { Text(item) },
                            )
                        }
                    }

                    OutlinedTextField(
                        value = scheduler,
                        onValueChange = { scheduler = it },
                        label = { Text("调度器 Scheduler") },
                        placeholder = { Text("如 normal / karras / simple / sgm_uniform") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        items(COMMON_SCHEDULERS, key = { "scheduler_$it" }) { item ->
                            SuggestionChip(
                                onClick = { scheduler = item },
                                label = { Text(item) },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedTextField(
                            value = widthText,
                            onValueChange = { widthText = it.filter { ch -> ch.isDigit() } },
                            label = { Text("宽度 Width") },
                            placeholder = { Text("1024") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = heightText,
                            onValueChange = { heightText = it.filter { ch -> ch.isDigit() } },
                            label = { Text("高度 Height") },
                            placeholder = { Text("1024") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ASPECT_SIZE_PRESETS.forEach { preset ->
                            AssistChip(
                                onClick = {
                                    widthText = preset.width.toString()
                                    heightText = preset.height.toString()
                                },
                                label = { Text(preset.label) },
                            )
                        }
                    }
                }

                // Source URL & Notes
                EditorSectionCard(title = "来源与笔记") {
                    OutlinedTextField(
                        value = sourceUrl,
                        onValueChange = { sourceUrl = it },
                        label = { Text("来源链接 Source URL") },
                        placeholder = { Text("可选：作品或模型参考页面链接") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("备注 Notes") },
                        placeholder = { Text("记录触发词、风格心得、调参说明…") },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // NSFW Safe Mode Tagging
                EditorSectionCard(title = "内容分级与隐私") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .clickable { isNsfw = !isNsfw }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "标记为 NSFW",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "开启全局 NSFW 隐藏开关时自动隐藏",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = isNsfw,
                            onCheckedChange = { isNsfw = it },
                        )
                    }
                }

                // Bottom Save CTA
                Button(
                    onClick = ::performSave,
                    enabled = isReadyToSave && !isSavingOrChecking,
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(vertical = 14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Save,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isEditMode) "保存修改" else "保存到提示词库",
                        style = MaterialTheme.typography.titleSmall,
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showParseDialog) {
        ParameterParseDialog(
            parseParameterText = viewModel::parseParameterText,
            defaultOverwrite = !isEditMode || positivePrompt.isBlank(),
            onDismiss = { showParseDialog = false },
            onApply = { parsed, overwrite ->
                applyParsedMetadata(parsed, overwriteExisting = overwrite)
                showParseDialog = false
                viewModel.showMessage("已一键解析并填入参数")
            },
        )
    }

    val activeDuplicateMatch = pendingDuplicateMatch
    val activeDuplicateEntry = pendingDuplicateEntry
    if (activeDuplicateMatch != null && activeDuplicateEntry != null) {
        DuplicateConflictDialog(
            match = activeDuplicateMatch,
            isBusy = libraryUiState.isBusy,
            onDismiss = {
                pendingDuplicateMatch = null
                pendingDuplicateEntry = null
            },
            onSelectAction = { action ->
                val existingId = activeDuplicateMatch.existingPrompt.id
                val incoming = activeDuplicateEntry
                val pendingUris = pendingImageUris.toList()
                pendingDuplicateMatch = null
                pendingDuplicateEntry = null
                viewModel.resolveDuplicateSave(
                    action = action,
                    existingId = existingId,
                    incoming = incoming,
                    newImageUriStrings = pendingUris,
                ) { targetPromptId ->
                    if (targetPromptId != null) {
                        onSaved(targetPromptId)
                    }
                }
            },
        )
    }
}

@Composable
private fun DuplicateConflictDialog(
    match: DuplicateMatch,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSelectAction: (DuplicateResolutionAction) -> Unit,
) {
    val existingTitle = match.existingPrompt.title.ifBlank { "未命名提示词" }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
            )
        },
        title = {
            Text(
                text = "检测到重复条目",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "命中原因：${match.reason.displayLabel}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = existingTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val metaLine = buildList {
                            if (match.existingPrompt.baseModel.isNotBlank()) {
                                add(match.existingPrompt.baseModel)
                            }
                            if (match.existingPrompt.updatedAt > 0L) {
                                add("更新于 ${formatTimestamp(match.existingPrompt.updatedAt)}")
                            }
                        }.joinToString(" · ")
                        if (metaLine.isNotEmpty()) {
                            Text(
                                text = metaLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { onSelectAction(DuplicateResolutionAction.OPEN_EXISTING) },
                        enabled = !isBusy,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("打开已有条目")
                    }

                    FilledTonalButton(
                        onClick = { onSelectAction(DuplicateResolutionAction.OVERWRITE_AND_ENRICH) },
                        enabled = !isBusy,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("覆盖更新已有条目并补全工作流与依赖")
                    }

                    OutlinedButton(
                        onClick = { onSelectAction(DuplicateResolutionAction.DELETE_EXISTING) },
                        enabled = !isBusy,
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.error.copy(alpha = 0.6f),
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("删除已有条目")
                    }

                    OutlinedButton(
                        onClick = { onSelectAction(DuplicateResolutionAction.INSERT_AS_NEW) },
                        enabled = !isBusy,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("仍要作为新条目收录")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

@Composable
private fun EditorSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            content()
        }
    }
}

@Composable
private fun EditorImageAttachmentStrip(
    existingImages: List<PromptImage>,
    coverImageId: String?,
    pendingImageUris: List<String>,
    isScanningPng: Boolean,
    onPickImages: () -> Unit,
    onRemovePendingUri: (String) -> Unit,
    onScanSinglePendingUri: (String) -> Unit,
    onDeleteExistingImage: (PromptImage) -> Unit,
) {
    val context = LocalContext.current

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            item(key = "add_image_tile") {
                Card(
                    onClick = onPickImages,
                    shape = MaterialTheme.shapes.small,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    modifier = Modifier.size(width = 104.dp, height = 128.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AddPhotoAlternate,
                            contentDescription = "选择本地图片",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp),
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "添加图片",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "支持多选 PNG",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            items(existingImages, key = { "existing_${it.id}" }) { img ->
                val isCover = img.id == coverImageId
                Box(
                    modifier = Modifier
                        .size(width = 104.dp, height = 128.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(File(img.localPath))
                            .crossfade(true)
                            .build(),
                        contentDescription = "已保存图片",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (isCover) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = "封面",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier
                                    .padding(3.dp)
                                    .size(12.dp),
                            )
                        }
                    }
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.65f),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(5.dp)
                            .size(24.dp)
                            .clip(CircleShape)
                            .clickable { onDeleteExistingImage(img) },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "删除已保存图片",
                                tint = Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = Color.Black.copy(alpha = 0.58f),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(5.dp),
                    ) {
                        Text(
                            text = "已保存",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
            }

            items(pendingImageUris, key = { "pending_$it" }) { uriStr ->
                Box(
                    modifier = Modifier
                        .size(width = 104.dp, height = 128.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(Uri.parse(uriStr))
                            .crossfade(true)
                            .build(),
                        contentDescription = "待导入图片",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.65f),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(5.dp)
                            .size(24.dp)
                            .clip(CircleShape)
                            .clickable { onRemovePendingUri(uriStr) },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "移除待导入图片",
                                tint = Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(5.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onScanSinglePendingUri(uriStr) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ImageSearch,
                                contentDescription = "识别 PNG 参数",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = "读参数",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
            }
        }

        if (isScanningPng) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "正在解析 PNG 元数据…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PngMetadataAutofillBanner(
    metadata: ParsedMetadata,
    onApplyOverwrite: () -> Unit,
    onApplyEmptyOnly: () -> Unit,
    onDismiss: () -> Unit,
) {
    val hasApiWorkflow = !metadata.workflowApiJson.isNullOrBlank()
    val hasUiWorkflow = !metadata.workflowUiJson.isNullOrBlank()
    val hasWorkflow = hasApiWorkflow || hasUiWorkflow

    val summaryParts = remember(metadata) {
        buildList {
            if (hasApiWorkflow && hasUiWorkflow) {
                val nodeSuffix = if (metadata.workflowNodeCount > 0) " (${metadata.workflowNodeCount} 节点)" else ""
                add("API+UI 工作流$nodeSuffix")
            } else if (hasApiWorkflow) {
                val nodeSuffix = if (metadata.workflowNodeCount > 0) " (${metadata.workflowNodeCount} 节点)" else ""
                add("API 工作流$nodeSuffix")
            } else if (hasUiWorkflow) {
                add("UI 工作流")
            }
            if (metadata.resources.isNotEmpty()) add("${metadata.resources.size} 个资源")
            if (metadata.positivePrompt.isNotBlank()) add("正向词")
            if (metadata.negativePrompt.isNotBlank()) add("负向词")
            if (metadata.baseModel.isNotBlank()) add("底模")
            if (metadata.seed.isNotBlank()) add("Seed")
            if (metadata.steps != null) add("Steps=${metadata.steps}")
            if (metadata.cfg != null) add("CFG=${formatCleanNumber(metadata.cfg!!)}")
            if (metadata.sampler.isNotBlank()) add("Sampler")
            if (metadata.width != null && metadata.height != null) {
                add("${metadata.width}×${metadata.height}")
            }
            if (metadata.loras.isNotEmpty()) add("${metadata.loras.size} 个 LoRA")
        }
    }

    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (hasWorkflow) Icons.Rounded.AccountTree else Icons.Rounded.AutoFixHigh,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = if (hasWorkflow) "已识别 PNG 工作流与参数" else "已识别 PNG 生成参数",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(24.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "忽略识别结果",
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Text(
                text = "包含：${summaryParts.joinToString(" · ")}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    onClick = onApplyOverwrite,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text("一键覆盖填入")
                }
                OutlinedButton(
                    onClick = onApplyEmptyOnly,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text("仅填空项")
                }
            }
        }
    }
}

@Composable
private fun ParameterParseDialog(
    parseParameterText: (String) -> ParsedMetadata,
    defaultOverwrite: Boolean,
    onDismiss: () -> Unit,
    onApply: (ParsedMetadata, Boolean) -> Unit,
) {
    val context = LocalContext.current
    var rawText by remember { mutableStateOf("") }
    var overwriteExisting by remember { mutableStateOf(defaultOverwrite) }

    val parsedPreview = remember(rawText) {
        if (rawText.isBlank()) null else parseParameterText(rawText)
    }
    val hasDetectedData = parsedPreview != null && !parsedPreview.isEmpty

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoFixHigh,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text("粘贴参数一键解析")
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "粘贴 A1111 / Civitai 参数文本块：",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = {
                            val clip = readTextFromClipboard(context)
                            if (!clip.isNullOrBlank()) {
                                rawText = clip
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentPaste,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("粘贴剪贴板")
                    }
                }

                OutlinedTextField(
                    value = rawText,
                    onValueChange = { rawText = it },
                    placeholder = {
                        Text(
                            text = "Positive prompt...\nNegative prompt: ...\nSteps: 28, Sampler: Euler, CFG scale: 7, Seed: 123456, Size: 832x1216, Model: ...",
                            style = AtelierPMonoTextStyle,
                        )
                    },
                    textStyle = AtelierPMonoTextStyle,
                    minLines = 5,
                    maxLines = 9,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (parsedPreview != null && !parsedPreview.isEmpty) {
                    val detectedLabels = buildList {
                        if (parsedPreview.positivePrompt.isNotBlank()) add("正向词")
                        if (parsedPreview.negativePrompt.isNotBlank()) add("负向词")
                        if (parsedPreview.baseModel.isNotBlank()) add("底模")
                        if (parsedPreview.seed.isNotBlank()) add("Seed")
                        parsedPreview.steps?.let { add("Steps=$it") }
                        parsedPreview.cfg?.let { add("CFG=${formatCleanNumber(it)}") }
                        if (parsedPreview.sampler.isNotBlank()) add("Sampler")
                        if (parsedPreview.scheduler.isNotBlank()) add("Scheduler")
                        if (parsedPreview.width != null && parsedPreview.height != null) {
                            add("${parsedPreview.width}×${parsedPreview.height}")
                        }
                        if (parsedPreview.loras.isNotEmpty()) add("${parsedPreview.loras.size} LoRA")
                    }
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "已识别：${detectedLabels.joinToString(" · ")}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { overwriteExisting = !overwriteExisting },
                ) {
                    Checkbox(
                        checked = overwriteExisting,
                        onCheckedChange = { overwriteExisting = it },
                    )
                    Text(
                        text = "覆盖表单中已填写的字段",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    parsedPreview?.let { onApply(it, overwriteExisting) }
                },
                enabled = hasDetectedData,
            ) {
                Text("填入表单")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

private fun readUriBytesBounded(context: Context, uri: Uri, maxBytes: Int): ByteArray? = runCatching {
    context.contentResolver.openInputStream(uri)?.use { input ->
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        out.toByteArray()
    }
}.getOrNull()
