# Changelog

Todos los cambios notables de este proyecto serán documentados en este archivo.

El formato está basado en [Keep a Changelog](https://keepachangelog.com/es-ES/1.0.0/),
y este proyecto adhiere a [Semantic Versioning](https://semver.org/lang/es/).

## [0.4.0] - 2026-01-25

### Agregado
- Verificación de estado de AICore antes de usar Gemini Nano con `checkStatus()`
- Mensajes de error detallados y específicos para problemas de Gemini Nano
- Detección automática de errores comunes:
  - Error -101: AICore no instalado
  - Error 606: AICore necesita tiempo para configurarse
  - Error PREPARATION_ERROR: Modelo preparándose
- Tarjeta de estado de Gemini Nano en la pestaña Configuración
- Botón para actualizar estado de Gemini Nano manualmente
- Diálogos informativos cuando Gemini Nano no está disponible
- Documentación completa en README sobre instalación y solución de problemas
- Sección de API del servidor en README

### Corregido
- **[CRÍTICO]** APKs de GitHub Releases ahora están firmados y son instalables
- Workflow de release ahora genera APKs debug firmados en lugar de unsigned
- Nombres de artefactos en GitHub Actions ahora incluyen número de versión
- Imports incorrectos de API de ML Kit GenAI Prompt
- Uso correcto de la API de Gemini Nano:
  - `Generation.getClient()` en lugar de constructor con opciones
  - `GenerateContentResponse.candidates[0].text` para obtener respuestas
  - `generateContentStream()` para respuestas en streaming
- Logging mejorado para debugging de errores de Gemini Nano

### Cambiado
- El método `initializeGeminiNano()` ahora devuelve `GeminiNanoStatus` con información detallada
- Mensajes de error más claros y accionables para el usuario
- README actualizado con requisitos específicos de Gemini Nano
- Estructura de workflows de GitHub Actions optimizada

### Técnico
- Uso de constantes numéricas para `FeatureStatus` (AVAILABLE=0, DOWNLOADABLE=1, DOWNLOADING=2, UNAVAILABLE=3)
- Manejo de contexto de aplicación mejorado para evitar memory leaks
- Anotación `@SuppressLint("StaticFieldLeak")` agregada para singleton

## [0.3.0] - 2026-01-XX

### Agregado
- Soporte inicial para Gemini Nano (ML Kit GenAI Prompt API)
- Integración con AICore para ejecución en NPU
- Configuración de API key para seguridad del servidor local
- Auto-copiar respuestas al portapapeles
- Verificación automática de actualizaciones de la app

### Corregido
- Estabilidad del servidor Ktor
- Manejo de errores en descarga de modelos

## [0.2.0] - 2025-XX-XX

### Agregado
- Servidor HTTP local con API REST
- Endpoints `/generate` y `/status`
- Soporte para autenticación con API key

## [0.1.1] - 2025-XX-XX

### Corregido
- Correcciones menores de estabilidad

## [0.1.0] - 2025-XX-XX

### Agregado
- Primera versión funcional
- Soporte para modelos MediaPipe LiteRT
- Descargador de modelos desde Hugging Face
- Interfaz de chat básica
- Gestión de modelos locales
