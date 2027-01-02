package com.cremerias.puntoventa.ui.admin;

import com.cremerias.puntoventa.model.ReglaPrecio;
import com.cremerias.puntoventa.service.admin.PreciosService;
import com.cremerias.puntoventa.ui.componentes.Campos;
import com.cremerias.puntoventa.ui.componentes.Cargador;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Formulario;
import com.cremerias.puntoventa.ui.componentes.Segmentado;
import com.cremerias.puntoventa.util.Dinero;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

/**
 * Lo mínimo para tener precios de venta: un solo porcentaje de ganancia para todo lo que se vende en las
 * sucursales. Es la regla general del canal «Público en sucursal»; las demás (por producto, categoría,
 * sucursal o con fechas) se ponen en «Ganancias y promociones».
 */
final class DialogoMargen {

    private DialogoMargen() {
    }

    static void mostrar(AdminContexto a, Runnable alGuardar) {
        LocalDate hoy = LocalDate.now();
        Cargador.ejecutar(() -> a.admin().precios().reglas().stream()
                .filter(r -> r.canal() == ReglaPrecio.Canal.PUBLICO && r.especificidad() == 0 && r.vigenteEn(hoy))
                .findFirst(), actual -> abrir(a, actual.orElse(null), alGuardar),
                e -> a.avisos().error("No se pudo abrir la ganancia: " + AdminContexto.mensaje(e)));
    }

    private static void abrir(AdminContexto a, ReglaPrecio actual, Runnable alGuardar) {
        Dialogo d = new Dialogo("Tu ganancia", "Con esto se calcula solo el precio de venta cuando surtes un "
                + "producto por primera vez. Siempre lo puedes cambiar.", "mdi2p-percent-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(520);
        Segmentado<ReglaPrecio.Tipo> tipo = new Segmentado<ReglaPrecio.Tipo>()
                .opcion(ReglaPrecio.Tipo.RECARGO_COSTO, "Sobre el costo")
                .opcion(ReglaPrecio.Tipo.MARGEN_PRECIO, "Sobre el precio");
        TextField porcentaje = new TextField();
        porcentaje.setId("margen-porcentaje");
        Campos.soloNumeros(porcentaje, 2);
        porcentaje.setAlignment(Pos.CENTER_RIGHT);
        porcentaje.setPromptText("Ej. 30");
        Formulario.Campo campo = Formulario.campo("¿Cuánto le ganas a lo que vendes?",
                Formulario.conUnidad(porcentaje, "%"));
        Label ejemplo = new Label("—");
        Label equivalencia = Ui.texto("", "campo-ayuda");
        VBox resumen = Formulario.resumen("Lo que te cuesta $100.00 se vende en", ejemplo, equivalencia);
        Runnable vista = () -> {
            campo.setError(null);
            Optional<ReglaPrecio> prueba = regla(tipo.getValor(), porcentaje.getText());
            ejemplo.setText(prueba.map(r -> Dinero.formatear(r.precioDesde(10000))).orElse("—"));
            equivalencia.setText(prueba.map(PreciosPagina::equivalente).map(t -> t + ".").orElse(""));
        };
        tipo.valorProperty().addListener((o, x, y) -> vista.run());
        porcentaje.textProperty().addListener((o, x, y) -> vista.run());
        if (actual != null) {
            tipo.setValor(actual.tipo());
            porcentaje.setText(actual.porcentaje().stripTrailingZeros().toPlainString());
        }
        vista.run();
        // La otra forma de calcular solo se enseña a quien ya la usa: aquí basta el porcentaje.
        boolean sobreElPrecio = actual != null && actual.tipo() == ReglaPrecio.Tipo.MARGEN_PRECIO;
        tipo.setVisible(sobreElPrecio);
        tipo.setManaged(sobreElPrecio);
        d.setContenido(tipo, campo, resumen, Ui.texto("Es la ganancia al público, para todos los productos y sucursales. "
                + "A tus tiendas se les cobra lo que costó. Si quieres ganarles algo, o un producto lleva otro porcentaje, "
                + "ponlo en «Ganancias y promociones».", "campo-ayuda"));
        BigDecimal[] revisada = new BigDecimal[1];
        Runnable guardar = () -> {
            Optional<ReglaPrecio> nueva = regla(tipo.getValor(), porcentaje.getText());
            if (nueva.isEmpty()) {
                campo.setError(porcentaje.getText().replace(".", "").isBlank() ? "Escribe el porcentaje."
                        : "Sobre el precio debe ser menor a 100 %.");
                return;
            }
            Optional<String> rara = PreciosService.gananciaRara(actual, nueva.get());
            if (rara.isPresent() && !nueva.get().porcentaje().equals(revisada[0])) {
                revisada[0] = nueva.get().porcentaje();
                d.mostrarError(rara.get() + " Si es correcto, pulsa «Guardar ganancia» otra vez.");
                porcentaje.requestFocus();
                return;
            }
            PreciosService.DatosRegla datos = new PreciosService.DatosRegla(actual == null ? null : actual.id(),
                    ReglaPrecio.Canal.PUBLICO, nueva.get().tipo(), nueva.get().porcentaje(), null, null, null, null,
                    actual == null ? LocalDate.now() : actual.vigenteDesde(), actual == null ? null : actual.vigenteHasta(),
                    actual == null ? null : actual.notas());
            a.guardar(d, "Ganancia guardada: " + PreciosService.porcentaje(nueva.get()),
                    () -> a.admin().precios().guardarRegla(datos, a.usuario()), alGuardar);
        };
        d.agregarBoton("Cancelar", null, d::cancelar, "flat");
        d.agregarBoton("Guardar ganancia", "mdi2c-check", guardar, "accent");
        d.setAlCancelar(d::cerrar);
        d.setAlConfirmar(guardar);
        d.setFocoInicial(porcentaje);
        d.vigilarCambios(porcentaje);
        a.dialogos().mostrar(d);
    }

    /** La regla como quedaría, para enseñar el ejemplo; vacío si el porcentaje no sirve. */
    private static Optional<ReglaPrecio> regla(ReglaPrecio.Tipo tipo, String texto) {
        BigDecimal pct;
        try {
            pct = new BigDecimal(texto == null ? "" : texto.strip());
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
        if (pct.signum() < 0 || (tipo == ReglaPrecio.Tipo.MARGEN_PRECIO && pct.compareTo(BigDecimal.valueOf(100)) >= 0)) {
            return Optional.empty();
        }
        return Optional.of(new ReglaPrecio(null, null, ReglaPrecio.Canal.PUBLICO, tipo, pct, null, null, null, null,
                LocalDate.now(), null, null, true));
    }
}
