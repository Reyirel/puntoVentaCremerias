"""Hace los manuales en PDF con los mismos textos de «¿Cómo se usa?» (GuiasPantallas.java).

Uso:  python docs/manuales/generar.py                      los cuatro manuales
      python docs/manuales/generar.py --sucursal "Centro"  cajero y supervisor con el nombre de esa sucursal
Necesita Edge o Chrome para hacer el PDF. Las fotos están en docs/manuales/img (datos de ejemplo).
"""
import argparse, html, pathlib, re, subprocess, tempfile

AQUI = pathlib.Path(__file__).resolve().parent
RAIZ = AQUI.parents[1]
GUIAS = RAIZ / 'src/main/java/com/cremerias/puntoventa/ui/tutorial/GuiasPantallas.java'
VERSION = re.search(r'<artifactId>puntoVentaCremerias</artifactId>.*?<version>([^<]+)', (RAIZ / 'pom.xml').read_text(encoding='utf-8'),
                    re.S).group(1)
NAVEGADORES = [r'C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe',
               r'C:\Program Files\Google\Chrome\Application\chrome.exe']

CSS = """
@page { size: Letter; margin: 17mm 16mm 16mm; }
* { box-sizing: border-box; }
body { font: 10.5pt/1.5 'Segoe UI', Arial, sans-serif; color: #2b2320; margin: 0; }
.portada { height: 240mm; display: flex; flex-direction: column; justify-content: center; page-break-after: always; }
.portada .marca { color: #b45309; font-weight: 600; font-size: 13pt; }
.portada h1 { font-size: 34pt; line-height: 1.1; margin: 6mm 0 4mm; }
.portada p { font-size: 13pt; color: #6b5c55; max-width: 130mm; margin: 0; }
.portada .pie { margin-top: 24mm; font-size: 10pt; }
h2 { font-size: 18pt; color: #8a3f06; margin: 0 0 2mm; break-after: avoid; }
h3 { font-size: 12pt; margin: 6mm 0 2mm; break-after: avoid; }
section { page-break-before: always; }
.portada + section { page-break-before: auto; }
.tecnico h2 { margin-top: 7mm; font-size: 15pt; }
.intro { font-size: 11.5pt; color: #5a4a43; margin: 0 0 4mm; }
img { width: 100%; border: 1px solid #e5dcd5; border-radius: 6px; display: block; margin: 0 0 4mm; }
.flujo { display: flex; gap: 3mm; margin: 0 0 5mm; }
.flujo div { flex: 1; background: #fdf1e7; border-radius: 6px; padding: 3mm; font-size: 9.5pt; line-height: 1.35; break-inside: avoid; }
.flujo b { display: block; color: #b45309; font-size: 13pt; }
.punto { break-inside: avoid; margin: 0 0 3.2mm; }
.punto b { display: block; }
table { border-collapse: collapse; width: 100%; margin: 2mm 0 4mm; }
th { text-align: left; background: #b45309; color: #fff; padding: 2mm 3mm; font-weight: 600; }
td { border-bottom: 1px solid #e5dcd5; padding: 2mm 3mm; vertical-align: top; }
tr { break-inside: avoid; }
td:first-child { width: 36%; font-weight: 600; }
.llenar td { height: 11mm; }
.indice a { display: flex; justify-content: space-between; color: inherit; text-decoration: none; padding: 1.3mm 0; border-bottom: 1px solid #efe7e1; }
.indice h3 { color: #b45309; margin: 3mm 0 1mm; }
.indice a { padding: .5mm 0; }
code, pre { font-family: Consolas, monospace; font-size: 9pt; background: #f6f1ed; border-radius: 3px; }
code { padding: 0 1mm; } pre { padding: 3mm; white-space: pre-wrap; }
.nota { background: #fdf1e7; padding: 3mm 4mm; border-radius: 6px; }
"""

CADENA = r'(?:"(?:[^"\\]|\\.)*"\s*\+?\s*)+'


def texto(java):
    return ''.join(re.findall(r'"((?:[^"\\]|\\.)*)"', java)).replace('\\"', '"')


def leer_guias():
    s = GUIAS.read_text(encoding='utf-8')
    trozos = re.split(r'Guia CAJA = new Guia\(|Map\.entry\("([^"]+)", new Guia\(', s)
    guias = {}
    for clave, cuerpo in zip(trozos[1::2], trozos[2::2]):
        m = re.match(r'\s*(%s),\s*(%s),' % (CADENA, CADENA), cuerpo)
        pasos = [texto(x) for x in re.findall(r'\be\(\s*"[^"]+",\s*(%s)\)' % CADENA, cuerpo)]
        puntos = [(texto(a), texto(b)) for a, b in
                  re.findall(r'\bp\(\s*"[^"]+",\s*(%s),\s*(%s)\)' % (CADENA, CADENA), cuerpo)]
        if not m or not pasos or not puntos:
            raise SystemExit('No se pudo leer la guía ' + str(clave))
        guias[clave or 'caja'] = (texto(m[1]), texto(m[2]), pasos, puntos)
    return guias


def pantalla(g, foto=None, ancla=''):
    nombre, para_que, pasos, puntos = g
    e = html.escape
    h = '<section id="%s"><h2>%s</h2><p class="intro">%s</p>' % (ancla, e(nombre), e(para_que))
    h += '<div class="flujo">' + ''.join('<div><b>%d</b>%s</div>' % (i, e(p)) for i, p in enumerate(pasos, 1)) + '</div>'
    if foto and (AQUI / 'img' / (foto + '.jpg')).exists():
        h += '<img src="%s">' % (AQUI / 'img' / (foto + '.jpg')).as_uri()
    return h + ''.join('<div class="punto"><b>%s</b>%s</div>' % (e(a), e(b)) for a, b in puntos) + '</section>'


def tabla(titulo, cabeza, filas, clase='', intro=''):
    e = html.escape
    return ('<section><h2>%s</h2>%s<table class="%s"><tr>%s</tr>%s</table></section>' % (
        e(titulo), '<p class="intro">%s</p>' % e(intro) if intro else '', clase, ''.join('<th>%s</th>' % e(c) for c in cabeza),
        ''.join('<tr>' + ''.join('<td>%s</td>' % e(c) for c in f) + '</tr>' for f in filas)))


DUDAS = [
    ('Se fue el internet', 'Sigue vendiendo. Todo se guarda en la computadora y se sube solo cuando regresa.'),
    ('El producto no aparece', 'Búscalo por su nombre. Si no está, avisa a la sede principal: le falta el alta o el precio.'),
    ('Dice que falta recibirlo', 'Llegó del almacén, pero nadie lo ha confirmado. El supervisor lo recibe en «Recepción».'),
    ('Dice que está caducado', 'No lo vendas. Apártalo y avisa a la sede principal.'),
    ('No me deja entrar por el horario', 'Avisa al administrador. Él te da acceso desde su «Inicio» y vuelves a intentar.'),
    ('Olvidé mi contraseña', 'El administrador te pone una nueva en «Usuarios y horarios».'),
    ('No salió el ticket', 'Revisa el papel y que la impresora esté prendida. Con F5 buscas la venta y lo imprimes otra vez.'),
    ('Cobré mal una venta', 'Con F5 búscala y cancélala. Pide autorización del supervisor.'),
    ('El cliente quiere regresar algo', 'Pide su ticket y pulsa F7. También pide autorización.'),
    ('Conté y creo que falta dinero', 'Escribe lo que de verdad hay en el cajón y anota qué pasó. La sede principal lo revisa.'),
]

HOJA = [('Sucursal', ''), ('Encargado y teléfono', ''), ('Teléfono de la sede principal', ''), ('Horario de la tienda', ''),
        ('Quién abre y quién cierra', ''), ('Dinero para dar cambio al empezar', ''), ('Días en que llega el surtido', ''),
        ('Dónde se guarda el papel de la impresora', ''), ('A quién llamar si falla la computadora', '')]

ADMIN = [('Para empezar el día', [('avisos', 'm_avisos')]),
         ('Almacén', [('compras', 'm_compras'), ('almacen', 'm_almacen'), ('caducidades', None), ('paquetes', None),
                      ('surtidos', 'm_surtidos'), ('ordenes', None), ('credito', None), ('sobra', None), ('no-cuadro', None),
                      ('ajustes', 'm_ajustes'), ('rutas', 'm_rutas'), ('distribuidores', None), ('descargas', None)]),
         ('Productos', [('productos', 'm_productos'), ('precios', 'm_precios'), ('productos-sucursal', 'm_productos-sucursal'),
                        ('limites', None)]),
         ('Ventas y dinero', [('ventas', 'm_ventas'), ('devoluciones', None), ('cortes', 'm_cortes'), ('gastos', 'm_gastos'),
                              ('nomina', None), ('comisiones', None), ('pago', None), ('indicadores', 'm_indicadores'),
                              ('comparar', None), ('quien-gana', None), ('cierre', None), ('mayoreo', None)]),
         ('Configuración', [('sucursales', 'm_sucursales'), ('usuarios', 'm_usuarios'), ('asistencia', None),
                            ('cajas', None), ('historial', 'm_historial')])]


def documento(titulo, para, cuerpo, sucursal, clase=''):
    e = html.escape
    return ('<!doctype html><html lang="es"><meta charset="utf-8"><title>%s</title><style>%s</style><body class="%s">'
            '<div class="portada"><div class="marca">Punto de venta Cremería</div><h1>%s</h1><p>%s</p>%s'
            '<p class="pie">Diciembre de 2026 · Versión %s<br>Las fotos usan datos de ejemplo.</p></div>%s</body></html>') % (
        e(titulo), CSS, clase, e(titulo), e(para), '<p><b>Sucursal %s</b></p>' % e(sucursal) if sucursal else '', VERSION, cuerpo)


def pdf(nombre, contenido):
    navegador = next((n for n in NAVEGADORES if pathlib.Path(n).exists()), None)
    if not navegador:
        raise SystemExit('Hace falta Edge o Chrome para hacer el PDF.')
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as t:
        origen = pathlib.Path(t) / 'manual.html'
        origen.write_text(contenido, encoding='utf-8')
        destino = AQUI / nombre
        subprocess.run([navegador, '--headless=new', '--disable-gpu', '--no-pdf-header-footer', '--allow-file-access-from-files',
                        '--user-data-dir=' + t + '/perfil', '--print-to-pdf=' + str(destino), origen.as_uri()],
                       check=True, capture_output=True, timeout=60)
        print(destino.name, destino.stat().st_size // 1024, 'KB')


def main():
    a = argparse.ArgumentParser()
    a.add_argument('--sucursal', default='')
    s = a.parse_args().sucursal
    g = leer_guias()
    fin = ' - ' + re.sub(r'[^\w -]', '', s) if s else ''
    dudas = tabla('¿Qué hago si…?', ['Pasa esto', 'Haz esto'], DUDAS)
    hoja = tabla('Datos de tu sucursal', ['Dato', 'Escríbelo aquí'], [(k, s if k == 'Sucursal' else v) for k, v in HOJA],
                 'llenar', 'Llénala una vez y déjala junto a la caja.')
    pdf('Manual del cajero%s.pdf' % fin, documento('Manual del cajero', 'Cómo vender, cobrar y cerrar tu turno.',
        pantalla(g['caja'], 'm_caja') + dudas + hoja, s))
    pdf('Manual del supervisor%s.pdf' % fin, documento('Manual del supervisor',
        'Cómo llevar tu sucursal: vender, recibir mercancía, hacer cortes y atender devoluciones.',
        pantalla(g['caja'], 'm_caja') + ''.join(pantalla(g['sup.' + k], 's_' + k) for k in
        ('recepcion', 'cortes', 'devoluciones', 'productos', 'indicadores')) + dudas + hoja, s))
    if s:
        return
    faltan = {k for k in g if not k.startswith('sup.') and k != 'caja'} - {k for _, l in ADMIN for k, _ in l}
    if faltan:
        raise SystemExit('Hay guías que no están en el manual del administrador: %s' % sorted(faltan))
    e = html.escape
    indice = '<section class="indice"><h2>Contenido</h2>' + ''.join('<h3>%s</h3>' % e(t) + ''.join(
        '<a href="#%s"><span>%s</span></a>' % (k, e(g[k][0])) for k, _ in l) for t, l in ADMIN) + '</section>'
    pdf('Manual del administrador.pdf', documento('Manual del administrador',
        'Todo lo que se hace desde la sede principal, pantalla por pantalla.',
        indice + ''.join(pantalla(g[k], f, k) for _, l in ADMIN for k, f in l), ''))
    pdf('Manual técnico.pdf', documento('Manual técnico', 'Para quien instala, actualiza y da mantenimiento al sistema.',
        '<section>' + (AQUI / 'tecnico.html').read_text(encoding='utf-8') + '</section>', '', 'tecnico'))


if __name__ == '__main__':
    main()
