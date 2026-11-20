# Reglas de R8 para la versión optimizada (release).
#
# El código propio de Stamp es pequeño: se conserva completo (nombres y miembros) para que
# el proveedor que lee WhatsApp, los datos guardados y las pruebas instrumentadas funcionen
# igual que en la versión de depuración. R8 sigue reduciendo las librerías (Compose, íconos,
# ML Kit, Coil), que son casi todo el peso de la app.
-keep class com.madeleine.stamp.** { *; }

# Para que los errores que se vean en el celular indiquen archivo y línea
-keepattributes SourceFile,LineNumberTable
