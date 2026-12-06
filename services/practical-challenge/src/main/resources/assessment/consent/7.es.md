# Consentimiento para el entorno de práctica

Antes de empezar, leé qué datos se registran mientras resolvés el desafío en el entorno de práctica.

## 1. Qué se registra

Mientras trabajás en el entorno, la aplicación registra únicamente la actividad que ocurre dentro de ese entorno:

- los archivos de tu proyecto: cuáles creás o modificás y cómo cambia su contenido;
- la terminal del entorno: los comandos que ejecutás y su resultado;
- Git: los cambios que guardás y enviás;
- el tutor de inteligencia artificial: los mensajes que intercambiás con él;
- el estado de conexión de la aplicación: si está conectada o no;
- cómo movés texto y dónde está tu atención: las operaciones de copiar y pegar en el IDE (al copiar, solo el rango y una huella del texto ya filtrado; al pegar, el contenido saneado hasta un tamaño máximo) y cada momento en que la aplicación de la evaluación pierde y recupera el foco mientras la sesión está activa;
- los bloques grandes de texto que entran a un archivo sin que uses el atajo de pegar, por ejemplo al arrastrar texto o al pegarlo desde el menú: se registra el archivo, el tamaño del bloque y una huella del texto ya filtrado, nunca el texto en sí;
- la vista previa de tu aplicación, en los desafíos que muestran una página web: cuándo se abre y se cierra su ventana, cuándo abrís y cerrás las herramientas para desarrolladores del navegador, un resumen de los errores que tu página escribe en la consola (cada mensaje se acorta y se le tachan los secretos), los mensajes que tu página escribe en esa consola (por ejemplo con console.log): el nivel, la primera línea de cada mensaje acortada y con los secretos tachados, el archivo del script y cuántas veces se repitió, en tandas acotadas, y los intentos de tu página de acceder a una dirección distinta de la permitida, y lo que escribís en la consola de las herramientas para desarrolladores de la vista previa: cada expresión que ejecutás (acortada y con los secretos tachados) y su resultado (el tipo y un resumen acortado, con los secretos tachados, o el error si falló);
- el uso del asistente de inteligencia artificial del entorno, en los desafíos que lo permiten: las preguntas que le hacés y las respuestas que recibís, el código que te devuelve (solo huellas del texto, para poder reconocerlo si después aparece en tu trabajo), los archivos que adjuntás como contexto (la ruta y una huella, no su contenido), las herramientas que el asistente pide usar y las que la política del desafío rechaza, y cuándo termina cada turno del asistente y cuánto consumió;
- los cambios que el asistente propone en tus archivos: la ruta del archivo, una huella del cambio propuesto, cuántas líneas agrega y cuántas quita, una huella de cada línea que agrega (no su texto), y qué hacés con cada cambio: si lo aceptás entero, si aceptás solo una parte, si lo rechazás o si no se pudo aplicar. Si después deshacés o borrás líneas que venían de un cambio del asistente, se registra el archivo, la huella de esas líneas, cuántas eran y si fue al deshacer o a mano;
- quién lanzó cada ejecución de tu código: si fuiste vos o fue el asistente;
- los cambios de configuración del IDE relacionados con la inteligencia artificial: qué ajuste cambió y una huella de sus valores, el anterior y el nuevo, no los valores, y si alguno de los archivos de esa configuración no se puede leer. Esa configuración es la del IDE del entorno y se guarda fuera de la carpeta de tu proyecto. Algunos ajustes admiten pocos valores (por ejemplo, activado o desactivado), así que en esos casos la huella alcanza para deducir el valor;
- una huella de tu equipo: la clave que la aplicación guarda en tu computadora para firmar el registro. No identifica a la persona ni dice qué programas o archivos hay en el equipo.

## 2. Qué no se registra

Nada de lo que está fuera del entorno de práctica:

- el resto de tu computadora: otros programas y archivos que no son del espacio de trabajo de este intento;
- la cámara;
- el micrófono;
- la pantalla: no se graba ni se captura;
- tus pulsaciones de teclado fuera del IDE;
- tu portapapeles fuera de las operaciones de pegar que hacés en el IDE: la aplicación no lo lee;
- el contenido de la página que ves en la vista previa ni lo que envía o recibe: solo se registran los hechos descritos en la sección 1;
- lo que hacés dentro de las herramientas para desarrolladores fuera de su consola: no se registra qué modificás en los elementos, en los estilos ni en las otras pestañas, solo que estuvieron abiertas y por cuánto tiempo;
- el texto de los bloques que entran sin el atajo de pegar: solo se registran su tamaño y la huella descritos en la sección 1.

Los secretos que coinciden con patrones conocidos (por ejemplo, tokens de acceso) se tachan antes de salir de tu computadora.

## 3. Para qué sirve

Sirve para conocer cómo resolviste el desafío, para revisar tu trabajo y para detectar copias entre entregas. También sirve para que el profesor vea cuánta ayuda de inteligencia artificial usaste y de qué manera, en los desafíos que la permiten. Si se corta la conexión no es una sanción: no te penaliza ni cambia tu resultado.

Deshabilitar las extensiones del entorno de práctica, en cambio, sí es una falta. Si la aplicación comprueba que deshabilitaste la que registra tu actividad (porque otra extensión del entorno la ve deshabilitada), el intento se desaprueba automáticamente con nota 0 y el profesor lo ve marcado como una señal grave. El profesor puede revisar esa evidencia y corregir la nota. Si esa extensión solo deja de registrar, por ejemplo porque el editor se colgó, no es una sanción: el profesor lo ve como una señal para revisar.

## 4. Comparación entre alumnos

Para detectar copias, lo que entregás se compara con lo que entregaron los demás alumnos del mismo desafío y curso:

- el código de las entregas;
- las huellas del texto que pegás o que insertás desde afuera del editor;
- la huella del equipo desde el que trabajás.

Estas comparaciones solo muestran coincidencias para que un profesor las revise. No son una acusación ni cambian tu nota por sí solas: dos alumnos pueden coincidir sin haber copiado, por ejemplo si comparten una computadora o si el desafío admite pocas soluciones. A los demás alumnos no se les muestra tu código.

## 5. Quién puede verlo

Los profesores del curso y el personal autorizado de la cátedra. Nadie más.

## 6. Cuánto tiempo se guarda

Se guarda durante cinco años.

## 7. Qué pasa si no aceptás

Si no aceptás, la aplicación no inicia la sesión y no se registra nada. Podés volver a leer este texto y aceptar cuando quieras.
