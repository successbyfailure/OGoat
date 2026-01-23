# Ogoat

Ogoat es una aplicación Android que permite ejecutar modelos de lenguaje (LLMs) de forma local utilizando MediaPipe GenAI (LiteRT). Incluye un servidor Ktor integrado para facilitar la comunicación y un descargador de modelos desde Hugging Face.

## Características

- **Ejecución Local de LLM**: Utiliza MediaPipe para correr modelos en el dispositivo.
- **Servidor Ktor**: Expone una API local para interactuar con el modelo.
- **Descargador HF**: Descarga automática de modelos compatibles desde Hugging Face.
- **Interfaz de Chat**: Interfaz sencilla para interactuar directamente con el modelo.

## Versión Actual

`0.1.1`

## Requisitos

- Android SDK 26+
- Conexión a Internet (solo para descarga de modelos)

## Desarrollo

### Estructura del Proyecto

- `app/src/main/java/com/mks/ogoat/ModelManager.kt`: Gestiona la carga y ejecución de los modelos.
- `app/src/main/java/com/mks/ogoat/OgoatService.kt`: Servicio de fondo que mantiene el servidor Ktor.
- `app/src/main/java/com/mks/ogoat/HFDownloader.kt`: Utilidad para descargar modelos de Hugging Face.
- `app/src/main/java/com/mks/ogoat/ChatActivity.kt`: UI de chat.

---

# Documentación del Agente (AI Guidelines)

Este proyecto utiliza un flujo de trabajo asistido por IA. Las siguientes reglas deben ser seguidas por cualquier agente de IA que trabaje en este repositorio.

## Reglas Generales

1. **Versionado Automático (Bumping)**:
   - Cada vez que se realice un cambio significativo en el código (nuevas funcionalidades, corrección de errores, cambios en la API), el agente **debe** incrementar el `versionName` en `app/build.gradle.kts`.
   - Si es un cambio menor o corrección: incrementar el tercer dígito (patch). Ejemplo: `0.1.1` -> `0.1.2`.
   - Si es una nueva funcionalidad: incrementar el segundo dígito (minor). Ejemplo: `0.1.1` -> `0.2.0`.
   - Si es un cambio mayor o ruptura de compatibilidad: incrementar el primer dígito (major). Ejemplo: `0.1.1` -> `1.0.0`.
   - El `versionCode` debe incrementarse en 1 con cada subida de versión.

2. **Documentación**:
   - Mantener el `README.md` actualizado con las nuevas capacidades.
   - Documentar las nuevas funciones en el código utilizando KDoc.

3. **Prácticas de Código**:
   - Seguir las convenciones de Kotlin de JetBrains.
   - Asegurarse de que las tareas de red se realicen fuera del hilo principal.
   - Gestionar correctamente los recursos de MediaPipe para evitar fugas de memoria.

## Instrucciones de Bumping para el Agente

Cuando el usuario pida realizar cambios en el código, el agente debe:
1. Analizar el alcance del cambio.
2. Aplicar los cambios solicitados.
3. Abrir `app/build.gradle.kts`.
4. Actualizar `versionName` según las reglas de SemVer mencionadas arriba.
5. Incrementar `versionCode` en 1.
6. Notificar al usuario sobre el incremento de versión realizado.
