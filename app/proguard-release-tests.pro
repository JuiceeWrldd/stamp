# Solo se usa al correr las pruebas contra la versión optimizada (-Pstamp.testBuildType=release).
# El ejecutor de pruebas espera encontrar estas librerías dentro de la app.
-keep class androidx.tracing.** { *; }
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
