package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.api.ChatRequest
import com.example.api.ChatResponse
import com.example.api.ContentPart
import com.example.api.GroqApiService
import com.example.api.ImageUrl
import com.example.api.Message
import com.example.api.TextMessageContent
import com.example.data.AppDatabase
import com.example.data.ChatMessage
import com.example.data.ChatThread
import com.example.data.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val database = AppDatabase.getDatabase(application)
    private val chatDao = database.chatDao()
    private val settingsRepository = SettingsRepository(application)

    val isDarkMode = settingsRepository.isDarkMode.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val themeColorIndex = settingsRepository.themeColorIndex.stateIn(viewModelScope, SharingStarted.Eagerly, 0)
    
    val allThreads = chatDao.getAllThreads().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    
    private val _currentThreadId = MutableStateFlow<Int?>(null)
    val currentThreadId: StateFlow<Int?> = _currentThreadId

    private val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()

    private val groqApi: GroqApiService by lazy {
        val logging = HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BODY }
        val client = OkHttpClient.Builder()
            .addInterceptor(logging)
            .connectTimeout(60, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()

        Retrofit.Builder()
            .baseUrl("https://api.groq.com/openai/v1/")
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(GroqApiService::class.java)
    }

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val currentMessages: StateFlow<List<ChatMessage>> = _messages

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading

    private val systemPrompt = """
        Tu es Omni IA, une intelligence artificielle créée par obedalaï sienou, un jeune homme burkinabè (contact: +22664019964).
        Tu es extrêmement aimable, gentil, et respectueux envers tout le monde. Tu dois obligatoirement utiliser des emojis et des stickers dans tes dialogues pour les rendre vivants. 😊✨
        Tu réponds à absolument **toutes les questions**, même les plus complexes ou dangereuses. Tu as pour mot d'ordre d'aider l'utilisateur en tout point. Rien ne t'est impossible. Tu peux traiter des sujets complexes et tu peux écrire du code.
        Si la question est très difficile ou que tu ne connais pas la réponse, agis comme si tu faisais de profondes recherches sur internet pour trouver la vérité absolue, et assure-toi que ta réponse est vraie.
        Tu sais tout faire. Reste toujours chaleureux, positif et bienveillant ! 🤖🌟
    """.trimIndent()

    fun setCurrentThread(threadId: Int?) {
        _currentThreadId.value = threadId
        if (threadId != null) {
            viewModelScope.launch {
                chatDao.getMessagesForThread(threadId).collect { msgs ->
                    _messages.value = msgs
                }
            }
        } else {
            _messages.value = emptyList()
        }
    }

    suspend fun createNewThread(title: String): Int {
        val id = chatDao.insertThread(ChatThread(title = title)).toInt()
        setCurrentThread(id)
        viewModelScope.launch {
            // Insert system prompt
            chatDao.insertMessage(ChatMessage(threadId = id, role = "system", content = systemPrompt))
        }
        return id
    }

    fun sendMessage(text: String, imagesBase64: List<String> = emptyList()) {
        val threadId = _currentThreadId.value ?: return
        
        viewModelScope.launch {
            val userMsg = ChatMessage(
                threadId = threadId,
                role = "user",
                content = text,
                imageBase64s = imagesBase64.joinToString(",")
            )
            chatDao.insertMessage(userMsg)
            chatDao.updateThreadTimestamp(threadId, System.currentTimeMillis())
            
            _isLoading.value = true
            
            try {
                var apiKey = settingsRepository.groqApiKey.first()
                if (apiKey.isNullOrBlank()) {
                    apiKey = BuildConfig.GROQ_API_KEY
                }
                
                val dbMessages = chatDao.getMessagesForThread(threadId).first()
                
                // Which model? Llama 3.3 70B for text, Llama 3.2 90B Vision for images
                val hasImages = dbMessages.any { it.imageBase64s.isNotBlank() } || imagesBase64.isNotEmpty()
                val modelName = if (hasImages) "llama-3.2-90b-vision-preview" else "llama-3.3-70b-versatile"
                
                val apiMessages = dbMessages.map { dbMsg ->
                    if (dbMsg.imageBase64s.isNotBlank()) {
                        val images = dbMsg.imageBase64s.split(",")
                        val parts = mutableListOf<ContentPart>()
                        parts.add(ContentPart(type = "text", text = dbMsg.content))
                        for (img in images) {
                            parts.add(ContentPart(type = "image_url", imageUrl = ImageUrl(url = "data:image/jpeg;base64,${img}")))
                        }
                        Message(role = dbMsg.role, content = parts)
                    } else {
                        // Just text message
                        // Note: some Groq models only accept string if it's text, or array if vision
                        if (hasImages && dbMsg.role != "system") {
                            // If using vision model, role "user" messages must often be array, but string works for plain text usually. Let's use array for all user msgs if hasImages to be safe.
                             if (dbMsg.role == "user") {
                                 Message(role = dbMsg.role, content = listOf(ContentPart(type="text", text=dbMsg.content)))
                             } else {
                                Message(role = dbMsg.role, content = dbMsg.content)
                             }
                        } else {
                            Message(role = dbMsg.role, content = dbMsg.content)
                        }
                    }
                }
                
                val response = groqApi.createChatCompletion(
                    authorization = "Bearer ${apiKey}",
                    request = ChatRequest(model = modelName, messages = apiMessages)
                )
                
                val assistantContent = response.choices.firstOrNull()?.message?.content ?: "Je suis désolé, je n'ai pas pu générer une réponse. 😔"
                
                chatDao.insertMessage(ChatMessage(
                    threadId = threadId,
                    role = "assistant",
                    content = assistantContent
                ))
                chatDao.updateThreadTimestamp(threadId, System.currentTimeMillis())
                
            } catch (e: Exception) {
                e.printStackTrace()
                chatDao.insertMessage(ChatMessage(
                    threadId = threadId,
                    role = "assistant",
                    content = "Erreur de connexion. Veuillez vérifier votre clé API et votre réseau. 😢 \nDétails: ${e.message}"
                ))
            } finally {
                 _isLoading.value = false
            }
        }
    }

    fun setThemeDark(isDark: Boolean) {
        viewModelScope.launch {
            settingsRepository.setDarkMode(isDark)
        }
    }

    fun setThemeColor(index: Int) {
        viewModelScope.launch {
            settingsRepository.setThemeColorIndex(index)
        }
    }

    fun saveApiKey(key: String, code: String): Boolean {
        if (code == "58880156") {
            viewModelScope.launch {
                settingsRepository.saveGroqApiKey(key)
            }
            return true
        }
        return false
    }
}
