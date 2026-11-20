# Stamp: creador de stickers para WhatsApp

App personal para Android (11 o superior). No usa servidores propios: todo se procesa en el celular.

## Cómo instalarla en tu celular
1. Descomprime esta carpeta y ábrela en Android Studio (File → Open → carpeta "Stamp").
2. Espera a que termine "Gradle Sync" (la primera vez descarga librerías y puede tardar unos minutos).
   Si Android Studio ofrece actualizar el plugin de Gradle (AGP), puedes aceptar.
3. En el celular: Ajustes → Acerca del teléfono → toca 7 veces "Número de compilación".
   Luego, en Opciones de desarrollador, activa "Depuración USB".
4. Conecta el celular por USB, elígelo arriba en Android Studio y dale ▶ Run.

## Clave para buscar GIF (gratis, una sola vez)
- Giphy: developers.giphy.com → Create an App → API → copia la API Key.
Pégala en la app: ⚙ Ajustes. (Tenor ya no acepta clientes nuevos de API: los GIF de tenor.com se traen con «Compartir → Stamp» o descargándolos a la galería.)

## Reglas de WhatsApp que la app ya cumple
- Stickers de 512×512 en WebP: fijos ≤ 100 KB, animados ≤ 500 KB y ≤ 10 s.
- Paquetes de 3 a 30 stickers. Un paquete es todo fijo o todo animado.
- Ícono del paquete de 96×96 (se crea con el primer sticker; puedes elegir otro tocando un sticker).
