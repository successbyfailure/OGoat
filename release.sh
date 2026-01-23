#!/bin/bash

# Leer la versión actual de build.gradle.kts
VERSION=$(grep "versionName =" app/build.gradle.kts | awk -F\" '{print $2}')

echo "Versión detectada: v$VERSION"

# Añadir todos los cambios
git add .

# Hacer commit con mensaje de versión
git commit -m "Release v$VERSION"

# Crear tag local
git tag -a "v$VERSION" -m "Versión v$VERSION"

echo "Cambios preparados y tag v$VERSION creado localmente."
echo "Ahora ejecuta: git push origin master --tags"
