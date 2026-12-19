package com.example.dart501counter

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Random

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    DartCounterApp()
                }
            }
        }
    }
}

// --- Farbschema für ausgewählte Elemente ---
val SelectedGreenContainer = Color(0xFFC8E6C9) // Leichtes Grün
val SelectedGreenText = Color(0xFF1B5E20)      // Dunkelgrüner Text
val ActivePlayerGreen = Color(0xFFD0F8CE)      // Sanftes Grün für aktiven Spieler
val ActivePlayerBorder = Color(0xFF2E7D32)     // Grüner Rahmen

// --- Enums für Spiel-Modi ---
enum class InMode(val displayName: String, val description: String) {
    STRAIGHT_IN("Straight In", "Jeder Treffer zählt ab dem 1. Wurf"),
    DOUBLE_IN("Double In", "Spiel muss mit einem Double eröffnet werden"),
    MASTER_IN("Master In", "Spiel muss mit Double oder Triple eröffnet werden")
}

enum class OutMode(val displayName: String, val description: String) {
    STRAIGHT_OUT("Straight Out", "Auschecken mit jedem beliebigen Feld"),
    DOUBLE_OUT("Double Out", "Auschecken nur mit einem Double-Feld (Standard)"),
    MASTER_OUT("Master Out", "Auschecken nur mit Double- oder Triple-Feld")
}

enum class BotDifficulty(val displayName: String, val avgScore: Int) {
    EASY("Anfänger", 35),
    MEDIUM("Mittel", 50),
    HARD("Profi", 70),
    EXPERT("Meister", 90)
}

// --- Data Models ---
data class PlayerData(
    val id: Int,
    val name: String,
    var score: Int,
    val isBot: Boolean = false,
    val botDifficulty: BotDifficulty = BotDifficulty.MEDIUM,
    var hasIn: Boolean = false
)

// --- ViewModel ---
class DartViewModel : ViewModel() {
    // Setup Konfiguration
    var selectedX01 by mutableIntStateOf(501)
    var selectedInMode by mutableStateOf(InMode.STRAIGHT_IN)
    var selectedOutMode by mutableStateOf(OutMode.DOUBLE_OUT)
    var numHumanPlayers by mutableIntStateOf(2)
    var playerNames = mutableStateListOf("", "", "", "", "")
    var enableBot by mutableStateOf(false)
    var botName by mutableStateOf("Fritz")
    var botDifficulty by mutableStateOf(BotDifficulty.MEDIUM)

    // Aktiver Spielzustand
    var gameStarted by mutableStateOf(false)
    var players = mutableStateListOf<PlayerData>()
    var activePlayerIndex by mutableIntStateOf(0)
    var inputScore by mutableStateOf("")
    var winner by mutableStateOf<PlayerData?>(null)
    var logText by mutableStateOf("")
    var isBotThinking by mutableStateOf(false)
    var hasHitInThisTurn by mutableStateOf(true)

    private val random = Random()

    val activePlayer: PlayerData?
        get() = if (players.isNotEmpty() && activePlayerIndex in players.indices) players[activePlayerIndex] else null

    fun startGame() {
        val list = mutableListOf<PlayerData>()
        val initialInState = (selectedInMode == InMode.STRAIGHT_IN)

        for (i in 0 until numHumanPlayers) {
            val name = playerNames.getOrNull(i)?.ifBlank { null } ?: "Spieler ${i + 1}"
            list.add(
                PlayerData(
                    id = i,
                    name = name,
                    score = selectedX01,
                    hasIn = initialInState
                )
            )
        }

        if (enableBot || numHumanPlayers == 1) {
            val name = botName.ifBlank { "Fritz" }
            list.add(
                PlayerData(
                    id = 99,
                    name = name,
                    score = selectedX01,
                    isBot = true,
                    botDifficulty = botDifficulty,
                    hasIn = initialInState
                )
            )
        }

        players.clear()
        players.addAll(list)
        activePlayerIndex = 0
        winner = null
        inputScore = ""
        hasHitInThisTurn = true
        gameStarted = true
        logText = "Spiel (${selectedX01} • ${selectedInMode.displayName} • ${selectedOutMode.displayName}) gestartet!"

        checkAndTriggerBotTurn()
    }

    fun submitScore() {
        val currentPlayer = activePlayer ?: return
        if (winner != null || isBotThinking || currentPlayer.isBot) return

        val score = inputScore.toIntOrNull() ?: 0

        if (score > 180) {
            logText = "Ungültige Punktzahl! Max. 180 möglich."
            inputScore = ""
            return
        }

        // Falls noch kein In erzielt wurde
        if (!currentPlayer.hasIn) {
            if (!hasHitInThisTurn || score == 0) {
                logText = "${currentPlayer.name} hat noch kein ${selectedInMode.displayName} getroffen."
                inputScore = ""
                advanceTurn()
                return
            } else {
                currentPlayer.hasIn = true
                logText = "${currentPlayer.name} eröffnet mit ${selectedInMode.displayName}!"
            }
        }

        processPlayerTurn(currentPlayer, score)
    }

    private fun processPlayerTurn(player: PlayerData, score: Int) {
        val nextScore = player.score - score

        when {
            nextScore == 0 -> {
                player.score = 0
                winner = player
                logText = "🎉 ${player.name} hat mit ${selectedOutMode.displayName} gewonnen!"
                inputScore = ""
                return
            }
            nextScore == 1 && (selectedOutMode == OutMode.DOUBLE_OUT || selectedOutMode == OutMode.MASTER_OUT) -> {
                logText = "${player.name}: Überworfen (Bust)! Rest 1 bei ${selectedOutMode.displayName} nicht möglich."
            }
            nextScore < 0 -> {
                logText = "${player.name}: Überworfen (Bust)!"
            }
            else -> {
                player.score = nextScore
                logText = "${player.name} wirft $score. Rest: ${player.score}"
            }
        }

        inputScore = ""
        advanceTurn()
    }

    private fun advanceTurn() {
        if (winner != null) return
        activePlayerIndex = (activePlayerIndex + 1) % players.size
        hasHitInThisTurn = true
        val nextPlayer = activePlayer ?: return
        logText = "${nextPlayer.name} ist am Zug."
        checkAndTriggerBotTurn()
    }

    private fun checkAndTriggerBotTurn() {
        val current = activePlayer ?: return
        if (current.isBot && winner == null) {
            isBotThinking = true
            viewModelScope.launch {
                delay(1200)
                simulateBotTurn(current)
                isBotThinking = false
            }
        }
    }

    private fun simulateBotTurn(bot: PlayerData) {
        if (winner != null) return

        // Bot In-Check
        if (!bot.hasIn) {
            val inChance = when (bot.botDifficulty) {
                BotDifficulty.EASY -> 0.30
                BotDifficulty.MEDIUM -> 0.55
                BotDifficulty.HARD -> 0.80
                BotDifficulty.EXPERT -> 0.95
            }
            if (random.nextDouble() < inChance) {
                bot.hasIn = true
                val turnScore = calculateBotScore(bot.score, bot.botDifficulty)
                processPlayerTurn(bot, turnScore)
            } else {
                logText = "${bot.name} verfehlt ${selectedInMode.displayName}."
                advanceTurn()
            }
            return
        }

        val turnScore = calculateBotScore(bot.score, bot.botDifficulty)
        processPlayerTurn(bot, turnScore)
    }

    private fun calculateBotScore(remainingScore: Int, difficulty: BotDifficulty): Int {
        // High chance of checkout if within range
        if (remainingScore in 2..170 && getCheckoutSuggestion(remainingScore, selectedOutMode) != null) {
            val checkoutChance = when (difficulty) {
                BotDifficulty.EASY -> 0.15
                BotDifficulty.MEDIUM -> 0.35
                BotDifficulty.HARD -> 0.65
                BotDifficulty.EXPERT -> 0.85
            }
            if (random.nextDouble() < checkoutChance) {
                return remainingScore
            }
        }

        val targetAvg = difficulty.avgScore
        val variation = (random.nextGaussian() * 15).toInt()
        var calculated = targetAvg + variation
        calculated = calculated.coerceIn(0, 180)

        if (calculated >= remainingScore) {
            calculated = if (remainingScore > 2) {
                (remainingScore - 2).coerceAtLeast(0)
            } else {
                0
            }
        } else if (remainingScore - calculated == 1 && selectedOutMode != OutMode.STRAIGHT_OUT) {
            calculated = (calculated - 1).coerceAtLeast(0)
        }

        return calculated
    }

    fun resetToSetup() {
        gameStarted = false
        inputScore = ""
    }

    fun resumeGame() {
        if (players.isNotEmpty()) {
            gameStarted = true
            checkAndTriggerBotTurn()
        }
    }

    fun restartSameGame() {
        startGame()
    }
}

// --- Haupt-App Composable ---
@Composable
fun DartCounterApp(viewModel: DartViewModel = viewModel()) {
    if (!viewModel.gameStarted) {
        SetupScreen(viewModel = viewModel)
    } else {
        GameScreen(viewModel = viewModel)
    }
}

// --- Setup Screen Component ---
@Composable
fun SetupScreen(viewModel: DartViewModel) {
    val scrollState = rememberScrollState()

    val greenChipColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = SelectedGreenContainer,
        selectedLabelColor = SelectedGreenText
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(scrollState),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "🎯 Dart X01 Zähler",
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 16.dp)
        )

        // Spielmodus (X01)
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Spielmodus (X01):",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(301, 501, 701, 901).forEach { x01 ->
                        FilterChip(
                            selected = (viewModel.selectedX01 == x01),
                            onClick = { viewModel.selectedX01 = x01 },
                            label = {
                                Text(
                                    text = "$x01",
                                    fontWeight = if (viewModel.selectedX01 == x01) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            colors = greenChipColors,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // In-Modus
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "In-Modus (Spieleröffnung):",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    InMode.entries.forEach { mode ->
                        FilterChip(
                            selected = (viewModel.selectedInMode == mode),
                            onClick = { viewModel.selectedInMode = mode },
                            label = {
                                Text(
                                    text = mode.displayName,
                                    fontSize = 11.sp,
                                    fontWeight = if (viewModel.selectedInMode == mode) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            colors = greenChipColors,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = viewModel.selectedInMode.description,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }

        // Out-Modus
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Out-Modus (Auschecken):",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    OutMode.entries.forEach { mode ->
                        FilterChip(
                            selected = (viewModel.selectedOutMode == mode),
                            onClick = { viewModel.selectedOutMode = mode },
                            label = {
                                Text(
                                    text = mode.displayName,
                                    fontSize = 11.sp,
                                    fontWeight = if (viewModel.selectedOutMode == mode) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            colors = greenChipColors,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = viewModel.selectedOutMode.description,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }

        // Anzahl Spieler
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Anzahl Spieler (1 bis 5):",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    (1..5).forEach { num ->
                        FilterChip(
                            selected = (viewModel.numHumanPlayers == num),
                            onClick = { viewModel.numHumanPlayers = num },
                            label = {
                                Text(
                                    text = "$num",
                                    fontWeight = if (viewModel.numHumanPlayers == num) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            colors = greenChipColors,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Spielernamen
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Spielernamen:",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
                Spacer(modifier = Modifier.height(8.dp))
                for (i in 0 until viewModel.numHumanPlayers) {
                    val defaultName = "Spieler ${i + 1}"
                    OutlinedTextField(
                        value = viewModel.playerNames[i],
                        onValueChange = { viewModel.playerNames[i] = it },
                        label = { Text(defaultName) },
                        placeholder = { Text(defaultName) },
                        singleLine = true,
                        trailingIcon = {
                            if (viewModel.playerNames[i].isNotEmpty()) {
                                IconButton(onClick = { viewModel.playerNames[i] = "" }) {
                                    Text("✕", fontSize = 14.sp, color = Color.Gray)
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .onFocusChanged { focusState ->
                                if (focusState.isFocused && viewModel.playerNames[i] == defaultName) {
                                    viewModel.playerNames[i] = ""
                                }
                            }
                    )
                }
            }
        }

        // Virtueller Gegner (KI)
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "🤖 Virtueller Gegner (KI)",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        if (viewModel.numHumanPlayers == 1) {
                            Text(
                                text = "Aktiviert für Einzelspieler",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                    }
                    Switch(
                        checked = viewModel.enableBot || viewModel.numHumanPlayers == 1,
                        onCheckedChange = { viewModel.enableBot = it },
                        enabled = viewModel.numHumanPlayers > 1
                    )
                }

                AnimatedVisibility(visible = viewModel.enableBot || viewModel.numHumanPlayers == 1) {
                    Column(modifier = Modifier.padding(top = 12.dp)) {
                        OutlinedTextField(
                            value = viewModel.botName,
                            onValueChange = { viewModel.botName = it },
                            label = { Text("Name der KI") },
                            placeholder = { Text("Fritz") },
                            singleLine = true,
                            trailingIcon = {
                                if (viewModel.botName.isNotEmpty()) {
                                    IconButton(onClick = { viewModel.botName = "" }) {
                                        Text("✕", fontSize = 14.sp, color = Color.Gray)
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { focusState ->
                                    if (focusState.isFocused && viewModel.botName == "Fritz") {
                                        viewModel.botName = ""
                                    }
                                }
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Schwierigkeitsgrad:",
                            fontWeight = FontWeight.Medium,
                            fontSize = 14.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            BotDifficulty.entries.forEach { diff ->
                                FilterChip(
                                    selected = (viewModel.botDifficulty == diff),
                                    onClick = { viewModel.botDifficulty = diff },
                                    label = {
                                        Text(
                                            text = diff.displayName,
                                            fontSize = 11.sp,
                                            fontWeight = if (viewModel.botDifficulty == diff) FontWeight.Bold else FontWeight.Normal
                                        )
                                    },
                                    colors = greenChipColors,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Action Buttons in Setup Screen
        if (viewModel.players.isNotEmpty() && viewModel.winner == null) {
            Button(
                onClick = { viewModel.resumeGame() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Text("▶️ Zurück zum laufenden Spiel", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }

            OutlinedButton(
                onClick = { viewModel.startGame() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("🔄 Neues Spiel Starten (${viewModel.selectedX01})", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        } else {
            Button(
                onClick = { viewModel.startGame() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("🎯 Spiel Starten (${viewModel.selectedX01})", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

// --- Game Screen Component ---
@Composable
fun GameScreen(viewModel: DartViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Header Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "${viewModel.selectedX01} Darts",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "${viewModel.selectedInMode.displayName} • ${viewModel.selectedOutMode.displayName}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.outline
                )
            }
            IconButton(onClick = { viewModel.resetToSetup() }) {
                Text("⚙️", fontSize = 20.sp)
            }
        }

        // Scoreboard
        val scrollState = rememberScrollState()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(scrollState)
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            viewModel.players.forEachIndexed { index, player ->
                val isActive = (index == viewModel.activePlayerIndex && viewModel.winner == null)
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (isActive) ActivePlayerGreen else MaterialTheme.colorScheme.surfaceVariant
                    ),
                    modifier = Modifier
                        .width(135.dp)
                        .then(
                            if (isActive) Modifier.border(
                                2.dp,
                                ActivePlayerBorder,
                                RoundedCornerShape(12.dp)
                            ) else Modifier
                        ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (player.isBot) "🤖 ${player.name}" else player.name,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (isActive) SelectedGreenText else Color.Unspecified,
                            maxLines = 1
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "${player.score}",
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isActive) SelectedGreenText else Color.Unspecified
                        )
                        if (!player.hasIn) {
                            Text(
                                text = "🔒 In benötigt",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.error
                            )
                        } else if (isActive) {
                            Text(
                                text = "🎯 Am Zug",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = ActivePlayerBorder
                            )
                        }
                    }
                }
            }
        }

        // Status / Log Box
        Text(
            text = viewModel.logText,
            fontSize = 14.sp,
            color = Color.Gray,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 4.dp)
        )

        // Main Interaction Section
        if (viewModel.winner == null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                val activePlayer = viewModel.activePlayer

                if (activePlayer != null && !activePlayer.isBot) {
                    // Check if In is needed
                    if (!activePlayer.hasIn) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (viewModel.hasHitInThisTurn) SelectedGreenContainer else MaterialTheme.colorScheme.secondaryContainer
                            ),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth(0.9f)
                                .padding(vertical = 4.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "🎯 ${viewModel.selectedInMode.displayName} erforderlich!",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        color = if (viewModel.hasHitInThisTurn) SelectedGreenText else Color.Unspecified
                                    )
                                    Text(
                                        text = "Eröffnungs-Treffer erzielt?",
                                        fontSize = 12.sp,
                                        color = if (viewModel.hasHitInThisTurn) SelectedGreenText else MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                                Switch(
                                    checked = viewModel.hasHitInThisTurn,
                                    onCheckedChange = { viewModel.hasHitInThisTurn = it }
                                )
                            }
                        }
                    } else {
                        // Checkout suggestion box
                        CheckoutSuggestionBox(score = activePlayer.score, outMode = viewModel.selectedOutMode)
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    // Score Input Preview
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.6f)
                            .background(
                                MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(8.dp)
                            )
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = viewModel.inputScore.ifEmpty { "0" },
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (viewModel.inputScore.isEmpty()) Color.Gray else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Dart Numpad
                    DartNumpad(
                        onDigitClick = { digit ->
                            if (viewModel.inputScore.length < 3) {
                                viewModel.inputScore += digit
                            }
                        },
                        onDeleteClick = {
                            if (viewModel.inputScore.isNotEmpty()) {
                                viewModel.inputScore = viewModel.inputScore.dropLast(1)
                            }
                        },
                        onSubmitClick = {
                            viewModel.submitScore()
                        }
                    )
                } else if (viewModel.isBotThinking) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        modifier = Modifier
                            .fillMaxWidth(0.9f)
                            .padding(24.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CircularProgressIndicator()
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = "🤖 ${activePlayer?.name ?: "Bot"} wirft...",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        } else {
            // Winner Card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier
                    .fillMaxWidth(0.9f)
                    .padding(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "🎉 SIEGER 🎉",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "${viewModel.winner?.name} gewinnt!",
                        fontSize = 26.sp,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(onClick = { viewModel.restartSameGame() }) {
                            Text("Revanche")
                        }
                        OutlinedButton(onClick = { viewModel.resetToSetup() }) {
                            Text("Setup")
                        }
                    }
                }
            }
        }

        // Restart / Setup Controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            OutlinedButton(onClick = { viewModel.restartSameGame() }) {
                Text("Neu Starten")
            }
            Button(
                onClick = { viewModel.resetToSetup() },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            ) {
                Text("Setup / Menü", color = Color.White)
            }
        }
    }
}

// --- Custom Numpad ---
@Composable
fun DartNumpad(
    onDigitClick: (String) -> Unit,
    onDeleteClick: () -> Unit,
    onSubmitClick: () -> Unit
) {
    val buttons = listOf(
        listOf("7", "8", "9"),
        listOf("4", "5", "6"),
        listOf("1", "2", "3"),
        listOf("⌫", "0", "OK")
    )

    Column(
        modifier = Modifier.fillMaxWidth(0.9f),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        buttons.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                row.forEach { symbol ->
                    Button(
                        onClick = {
                            when (symbol) {
                                "⌫" -> onDeleteClick()
                                "OK" -> onSubmitClick()
                                else -> onDigitClick(symbol)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(56.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = when (symbol) {
                            "OK" -> ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                            "⌫" -> ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            )
                            else -> ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    ) {
                        Text(text = symbol, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

// --- Checkout-Vorschlag Component ---
@Composable
fun CheckoutSuggestionBox(score: Int, outMode: OutMode) {
    val suggestion = getCheckoutSuggestion(score, outMode) ?: return

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer
        ),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth(0.9f)
            .padding(vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = "🎯 Checkout (${outMode.displayName}): ",
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
            )
            Text(
                text = suggestion,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.sp
            )
        }
    }
}

// --- Checkout Berechnungs-Algorithmus ---
fun getCheckoutSuggestion(score: Int, outMode: OutMode): String? {
    if (score <= 0) return null

    return when (outMode) {
        OutMode.STRAIGHT_OUT -> {
            if (score <= 20) return "S$score"
            if (score <= 40 && score % 2 == 0) return "D${score / 2} oder S$score"
            if (score <= 60 && score % 3 == 0) return "T${score / 3}"
            if (score in 21..60) return "S20 - S${score - 20}"
            getTwoDartCheckout(score, OutMode.STRAIGHT_OUT) ?: "Setup-Wurf"
        }
        OutMode.DOUBLE_OUT -> {
            if (score == 1) return "Rest 1 - Bust bei Double Out"
            if (score in 2..170) {
                val impossible = setOf(159, 162, 163, 165, 166, 168, 169)
                if (impossible.contains(score)) return "Kein direkter Checkout"

                if (score <= 40 && score % 2 == 0) return "D${score / 2}"
                if (score == 50) return "Bullseye"

                val bigFinishes = mapOf(
                    170 to "T20 - T20 - Bullseye",
                    167 to "T20 - T19 - Bullseye",
                    164 to "T20 - T18 - Bullseye",
                    161 to "T20 - T17 - Bullseye",
                    160 to "T20 - T20 - D20",
                    158 to "T20 - T20 - D19",
                    157 to "T20 - T19 - D20",
                    156 to "T20 - T20 - D18",
                    155 to "T20 - T19 - D19",
                    154 to "T20 - T18 - D20",
                    153 to "T20 - T19 - D18",
                    152 to "T20 - T20 - D16",
                    151 to "T20 - T17 - D20",
                    150 to "T20 - T18 - D18",
                    149 to "T20 - T19 - D16",
                    148 to "T20 - T16 - D20",
                    147 to "T20 - T17 - D18",
                    146 to "T20 - T18 - D16",
                    145 to "T20 - T15 - D20",
                    144 to "T20 - T20 - D12",
                    143 to "T20 - T17 - D16",
                    142 to "T20 - T14 - D20",
                    141 to "T20 - T15 - D18",
                    140 to "T20 - T16 - D16"
                )
                bigFinishes[score]?.let { return it }

                if (score in 101..139) {
                    val rem = score - 60
                    val twoDartPath = getTwoDartCheckout(rem, OutMode.DOUBLE_OUT)
                    if (twoDartPath != null) return "T20 - $twoDartPath"

                    val rem19 = score - 57
                    val twoDartPath19 = getTwoDartCheckout(rem19, OutMode.DOUBLE_OUT)
                    if (twoDartPath19 != null) return "T19 - $twoDartPath19"
                }

                return getTwoDartCheckout(score, OutMode.DOUBLE_OUT) ?: "Setup-Wurf"
            }
            null
        }
        OutMode.MASTER_OUT -> {
            if (score == 1) return "Rest 1 - Bust bei Master Out"
            if (score in 2..180) {
                if (score <= 40 && score % 2 == 0) return "D${score / 2}"
                if (score <= 60 && score % 3 == 0) return "T${score / 3}"
                if (score == 50) return "Bullseye"

                val twoDart = getTwoDartCheckout(score, OutMode.MASTER_OUT)
                if (twoDart != null) return twoDart

                if (score > 60) {
                    val rem = score - 60
                    val twoDartRem = getTwoDartCheckout(rem, OutMode.MASTER_OUT)
                    if (twoDartRem != null) return "T20 - $twoDartRem"
                }

                return "Setup-Wurf (Master Out)"
            }
            null
        }
    }
}

private fun getTwoDartCheckout(score: Int, outMode: OutMode): String? {
    if (score <= 0) return null

    return when (outMode) {
        OutMode.STRAIGHT_OUT -> {
            if (score <= 20) "S$score"
            else if (score <= 40 && score % 2 == 0) "D${score / 2}"
            else if (score <= 60 && score % 3 == 0) "T${score / 3}"
            else {
                for (s in 20 downTo 1) {
                    val rem = score - s
                    if (rem in 1..20) return "S$s - S$rem"
                }
                null
            }
        }
        OutMode.DOUBLE_OUT -> {
            if (score <= 40 && score % 2 == 0) return "D${score / 2}"
            if (score == 50) return "Bullseye"

            for (single in 1..20) {
                val rem = score - single
                if (rem in 2..40 && rem % 2 == 0) return "S$single - D${rem / 2}"
                if (rem == 50) return "S$single - Bullseye"
            }

            for (num in 20 downTo 1) {
                val triple = num * 3
                val rem = score - triple
                if (rem in 2..40 && rem % 2 == 0) return "T$num - D${rem / 2}"
                if (rem == 50) return "T$num - Bullseye"
            }
            null
        }
        OutMode.MASTER_OUT -> {
            if (score <= 40 && score % 2 == 0) return "D${score / 2}"
            if (score <= 60 && score % 3 == 0) return "T${score / 3}"
            if (score == 50) return "Bullseye"

            for (s in 1..20) {
                val rem = score - s
                if (rem in 2..40 && rem % 2 == 0) return "S$s - D${rem / 2}"
                if (rem in 3..60 && rem % 3 == 0) return "S$s - T${rem / 3}"
                if (rem == 50) return "S$s - Bullseye"
            }

            for (t in 20 downTo 1) {
                val triple = t * 3
                val rem = score - triple
                if (rem in 2..40 && rem % 2 == 0) return "T$t - D${rem / 2}"
                if (rem in 3..60 && rem % 3 == 0) return "T$t - T${rem / 3}"
                if (rem == 50) return "T$t - Bullseye"
            }
            null
        }
    }
}
