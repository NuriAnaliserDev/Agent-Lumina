# Lumina Agent - Android Application

Terminal-style AI assistant for Android with Git, AI, and automation capabilities.

## Features

- **AI Integration**: Support for Google Gemini, OpenAI, Groq, and Local Ollama
- **Git Operations**: Full Git support via JGit library
- **Terminal Emulator**: Built-in shell execution
- **Accessibility Service**: AI-powered automation and assistance
- **Memory System**: Room database for chat history and memories
- **Termux Bridge**: Integration with Termux

## Build Instructions

### Prerequisites

- Android Studio Hedgehog | 2023.1.1 or later
- JDK 17 or later
- Android SDK 34 (compileSdk)
- Gradle 8.4 or later

### Setup

1. **Clone and Open**
   ```bash
   git clone https://github.com/NuriAnaliserDev/Agent-Lumina-APP.git
   cd Agent-Lumina-APP
   ```
   Open the project in Android Studio.

2. **Configure SDK**
   - Open `File > Project Structure`
   - Set SDK Location to your Android SDK
   - Ensure compileSdk is 34

3. **Add API Keys**

   Create `local.properties` with your API keys:
   ```properties
   gemini.api.key=YOUR_GEMINI_API_KEY
   ```

   Or set in `app/build.gradle`:
   ```groovy
   buildConfigField "String", "GEMINI_API_KEY", "\"your-api-key\""
   ```

4. **Build**

   ```bash
   # Using Gradle wrapper (Linux/Mac)
   ./gradlew assembleDebug

   # Using Gradle wrapper (Windows)
   gradlew.bat assembleDebug

   # Build release APK
   ./gradlew assembleRelease
   ```

### Running Tests

```bash
./gradlew test
./gradlew connectedAndroidTest
```

## Configuration

### API Endpoints

Default Lumina API URL: `http://localhost:8000`

To connect to remote API, change in `app/src/main/java/com/example/terminal/network/LuminaClient.kt`:

```kotlin
companion object {
    private const val BASE_URL = "https://your-lumina-api.onrender.com/"
}
```

### Supported AI Providers

| Provider | Configuration |
|----------|---------------|
| Google Gemini | Set `GEMINI_API_KEY` |
| OpenAI | Set `OPENAI_API_KEY` in API |
| Groq | Set `GROQ_API_KEY` in API |
| Local Ollama | Set OLLAMA_URL in settings |

## Architecture

```
app/
├── src/main/
│   ├── java/com/example/terminal/
│   │   ├── AIHandler.kt         # AI request handling
│   │   ├── AuthActivity.kt      # Authentication UI
│   │   ├── GitHandler.kt        # Git operations
│   │   ├── MainActivity.kt      # Main terminal UI
│   │   ├── SettingsActivity.kt  # App settings
│   │   ├── ShellHandler.kt      # Shell execution
│   │   ├── bridge/              # Termux integration
│   │   ├── database/            # Room DB (ChatMessage)
│   │   ├── network/             # API clients
│   │   ├── service/             # Accessibility service
│   │   └── utils/               # Utilities
│   └── res/
│       ├── layout/              # XML layouts
│       ├── values/              # Strings, colors, themes
│       └── xml/                 # Accessibility config
└── src/test/                    # Unit tests
```

## Dependencies

- **AndroidX**: Core KTX, AppCompat, ConstraintLayout, Material
- **Room**: Local database with KSP
- **JGit**: Git operations
- **Google AI SDK**: Gemini integration
- **Kotlin**: 1.9.24

## License

MIT License
