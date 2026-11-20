# Reglas solo para el APK de pruebas instrumentadas cuando se prueba la versión optimizada.
# Las librerías de androidx.test usan anotaciones de Error Prone que no van en el APK.
-dontwarn com.google.errorprone.annotations.**
