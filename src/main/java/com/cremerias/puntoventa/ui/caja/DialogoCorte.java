package com.cremerias.puntoventa.ui.caja;

import atlantafx.base.controls.Spacer;
import com.cremerias.puntoventa.model.ResumenTurno;
import com.cremerias.puntoventa.ui.componentes.Campos;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Dialogos;
import com.cremerias.puntoventa.util.Dinero;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

/** Corte de caja: resumen del turno y conteo del efectivo por denominación. */
public final class DialogoCorte {

    public interface Resultado {
        void cerrar(long contado, String notas);
    }

    /** Billetes y monedas mexicanos, en centavos. */
    private static final long[] DENOMINACIONES = {100000, 50000, 20000, 10000, 5000, 2000, 1000, 500, 200, 100, 50};

    /** Más de esto de una sola denominación casi seguro es dinero escrito donde van las piezas. */
    private static final long MUCHAS_PIEZAS = 200;
    private static final long MUCHOS_BILLETES_GRANDES = 50;

    private static final PseudoClass FALTANTE = PseudoClass.getPseudoClass("faltante");
    private static final PseudoClass SOBRANTE = PseudoClass.getPseudoClass("sobrante");

    private DialogoCorte() {
    }

    /**
     * @param ciego en una sucursal no se dice cuánto debe haber ni si falta o sobra: se cuenta de verdad y la
     *              diferencia la ve la sede principal
     */
    public static void mostrar(Dialogos dialogos, ResumenTurno r, boolean ciego, Resultado alCerrar) {
        mostrar(dialogos, r, ciego, "Cuenta el efectivo del cajón y registra el cierre del turno.", alCerrar);
    }

    public static void mostrar(Dialogos dialogos, ResumenTurno r, boolean ciego, String indicacion, Resultado alCerrar) {
        Dialogo d = new Dialogo("Corte de caja", indicacion,
                "mdi2c-calculator-variant-outline", Dialogo.Tono.ACENTO);
        d.setPrefWidth(1040);

        // Resumen
        VBox resumen = new VBox(8);
        resumen.getStyleClass().add("corte-resumen");
        if (ciego) {
            Label cuenta = new Label("Cuenta todo el efectivo del cajón, también el dinero para dar cambio con el "
                    + "que empezaste.");
            cuenta.setWrapText(true);
            cuenta.getStyleClass().add("texto-ayuda");
            resumen.getChildren().addAll(titulo("Turno de " + r.turno().usuarioNombre()), cuenta, new Spacer(8),
                    texto("Ventas realizadas", String.valueOf(r.numeroVentas())),
                    texto("Ventas canceladas", String.valueOf(r.numeroCanceladas())),
                    texto("Devoluciones", String.valueOf(r.numeroDevoluciones())));
        } else {
            llenarResumen(resumen, r);
        }
        resumen.setPrefWidth(320);
        resumen.setMinWidth(300);

        // Conteo
        GridPane conteo = new GridPane(10, 6);
        conteo.getStyleClass().add("corte-conteo");
        List<TextField> campos = new ArrayList<>();
        List<Label> subtotales = new ArrayList<>();
        Label totalContado = new Label(Dinero.formatear(0));
        totalContado.getStyleClass().add("corte-contado-monto");
        Label diferencia = new Label();
        diferencia.getStyleClass().add("corte-diferencia");

        TextField[] notasRef = new TextField[1];
        Runnable recalcular = () -> {
            long total = 0;
            boolean empezo = false;
            for (int i = 0; i < DENOMINACIONES.length; i++) {
                String t = campos.get(i).getText();
                empezo |= t != null && !t.isBlank();
                long piezas = t == null || t.isBlank() ? 0 : Long.parseLong(t);
                long sub = piezas * DENOMINACIONES[i];
                subtotales.get(i).setText(piezas == 0 ? "" : Dinero.formatear(sub));
                total += sub;
            }
            totalContado.setText(Dinero.formatear(total));
            totalContado.setUserData(total);
            if (ciego) {
                diferencia.setStyle("-fx-text-fill: -texto-secundario;");
                diferencia.setText(empezo ? "" : "Escribe cuántos billetes y monedas de cada uno hay en el cajón");
                return;
            }
            long dif = total - r.efectivoEsperado();
            // Antes de contar nada no se dice «Faltan…» en rojo ni se exige el motivo: asustaba al cajero.
            boolean mostrarDif = empezo || r.efectivoEsperado() == 0;
            diferencia.setText(!mostrarDif ? "Escribe cuántos billetes y monedas de cada uno hay en el cajón"
                    : dif == 0 ? "Cuadra exacto" : (dif < 0 ? "Faltan " : "Sobran ") + Dinero.formatear(Math.abs(dif)));
            // Todavía sin contar: gris, no el verde de «Cuadra exacto».
            diferencia.setStyle(mostrarDif ? "" : "-fx-text-fill: -texto-secundario;");
            diferencia.pseudoClassStateChanged(FALTANTE, mostrarDif && dif < 0);
            diferencia.pseudoClassStateChanged(SOBRANTE, mostrarDif && dif > 0);
            if (notasRef[0] != null) {
                boolean pedir = mostrarDif && dif != 0;
                notasRef[0].setPromptText(pedir ? "¿Por qué " + (dif < 0 ? "falta" : "sobra") + " dinero? (obligatorio)"
                        : "Notas del cierre (opcional)");
            }
        };

        for (int i = 0; i < DENOMINACIONES.length; i++) {
            long valor = DENOMINACIONES[i];
            Label nombre = new Label(valor >= 2000 ? "Billete " + Dinero.formatear(valor).replace(".00", "")
                    : "Moneda " + (valor < 100 ? "50¢" : Dinero.formatear(valor).replace(".00", "")));
            nombre.getStyleClass().add("corte-denominacion");
            TextField piezas = new TextField();
            piezas.setPrefColumnCount(4);
            piezas.setMinWidth(72);
            piezas.getStyleClass().add("corte-piezas");
            Campos.soloNumeros(piezas, 0);
            piezas.setAccessibleText("Cuántas piezas de " + nombre.getText().toLowerCase());
            piezas.textProperty().addListener((o, a, b) -> recalcular.run());
            Label sub = new Label();
            sub.getStyleClass().add("corte-subtotal");
            sub.setMinWidth(96);
            sub.setAlignment(Pos.CENTER_RIGHT);
            campos.add(piezas);
            subtotales.add(sub);
            int columna = i < 6 ? 0 : 3;
            int renglon = i < 6 ? i : i - 6;
            if (columna > 0) {
                GridPane.setMargin(nombre, new javafx.geometry.Insets(0, 0, 0, 24));
            }
            conteo.add(nombre, columna, renglon);
            conteo.add(piezas, columna + 1, renglon);
            conteo.add(sub, columna + 2, renglon);
        }
        TextField notas = new TextField();
        notas.setPromptText(ciego ? "¿Algo que deba saber la sede? Ej. pagué a un proveedor (opcional)"
                : "Notas del cierre (opcional)");
        notas.setAccessibleText("Notas del cierre; si no cuadra, explica la diferencia");
        notasRef[0] = notas;

        Label etiquetaContado = new Label("EFECTIVO CONTADO");
        etiquetaContado.getStyleClass().add("corte-contado-etiqueta");
        diferencia.setWrapText(true);
        diferencia.setMinWidth(0);
        VBox textosContado = new VBox(2, etiquetaContado, diferencia);
        textosContado.setMinWidth(0);
        textosContado.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(textosContado, Priority.ALWAYS);
        totalContado.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        HBox cajaContado = new HBox(16, textosContado, totalContado);
        cajaContado.getStyleClass().add("corte-contado");
        cajaContado.setAlignment(Pos.CENTER_LEFT);

        VBox derecha = new VBox(14, titulo("¿Cuántos hay de cada uno?"), conteo);
        HBox.setHgrow(derecha, Priority.ALWAYS);
        HBox cuerpo = new HBox(24, resumen, derecha);
        d.setContenido(cuerpo);
        // Lo contado y las notas, siempre a la vista arriba de los botones: en pantallas bajas quedaban escondidos.
        HBox abajo = new HBox(16, cajaContado, notas);
        abajo.setAlignment(Pos.CENTER_LEFT);
        cajaContado.setPrefWidth(480);
        notas.setPrefWidth(480);
        notas.setMinWidth(0);
        HBox.setHgrow(cajaContado, Priority.ALWAYS);
        HBox.setHgrow(notas, Priority.ALWAYS);
        d.setAntesDelPie(abajo);
        recalcular.run();

        boolean[] avisadoSinConteo = {false};
        String[] muchosAceptados = {null};
        Runnable cerrar = () -> {
            // «1000» en el renglón de $500 suele ser el dinero, no cuántos billetes: se pregunta una vez.
            for (int i = 0; i < DENOMINACIONES.length; i++) {
                String t = campos.get(i).getText();
                long piezas = t == null || t.isBlank() ? 0 : Long.parseLong(t);
                if (piezas <= limite(DENOMINACIONES[i]) || (i + ":" + t).equals(muchosAceptados[0])) {
                    continue;
                }
                muchosAceptados[0] = i + ":" + t;
                String que = DENOMINACIONES[i] >= 2000 ? "billetes" : "monedas";
                d.mostrarError("Escribiste " + String.format("%,d", piezas) + " " + que + " de "
                        + (DENOMINACIONES[i] < 100 ? "50¢" : Dinero.formatear(DENOMINACIONES[i]).replace(".00", "")) + " ("
                        + Dinero.formatear(piezas * DENOMINACIONES[i]) + "). Aquí va cuántos hay, no cuánto dinero. "
                        + "Si está bien, pulsa «Cerrar turno» otra vez.");
                campos.get(i).requestFocus();
                campos.get(i).selectAll();
                return;
            }
            long contado = (Long) totalContado.getUserData();
            long dif = contado - r.efectivoEsperado();
            if (contado == 0 && (ciego || r.efectivoEsperado() > 0) && !avisadoSinConteo[0]) {
                // Lo más común es haber olvidado contar: se avisa una vez y un segundo clic cierra.
                avisadoSinConteo[0] = true;
                d.mostrarError("No contaste efectivo" + (ciego ? "" : " y se esperaban "
                        + Dinero.formatear(r.efectivoEsperado())) + ". Escribe cuántos billetes y monedas hay; si de verdad no hay nada, pulsa "
                        + "«Cerrar turno» otra vez.");
                campos.getFirst().requestFocus();
                return;
            }
            if (!ciego && dif != 0 && (notas.getText() == null || notas.getText().isBlank())) {
                d.mostrarError((dif < 0 ? "Faltan " : "Sobran ") + Dinero.formatear(Math.abs(dif))
                        + ". Escribe en las notas por qué no cuadra (por ejemplo: «pagué a un proveedor», "
                        + "«di cambio de más»). Queda anotado en el corte.");
                notas.requestFocus();
                return;
            }
            d.cerrar();
            alCerrar.cerrar(contado, notas.getText());
        };
        d.agregarBoton("Regresar", null, d::cancelar, "flat");
        // Contar el cajón lleva su tiempo: un Esc de más no debe borrarlo.
        d.vigilarCambios(conteo, notas);
        javafx.scene.control.Button botonCerrar =
                d.agregarBoton("Cerrar turno", "mdi2c-cash-check", cerrar, "accent", "large");
        d.setAlCancelar(d::cerrar);
        // Enter pasa a la siguiente denominación (se cuenta sin soltar el teclado); desde la última o
        // desde las notas lleva al botón, y un segundo Enter confirma (evita cerrar el turno por accidente).
        d.setAlConfirmar(() -> {
            javafx.scene.Node foco = botonCerrar.getScene() == null ? null : botonCerrar.getScene().getFocusOwner();
            int i = campos.indexOf(foco);
            if (i >= 0 && i < campos.size() - 1) {
                campos.get(i + 1).requestFocus();
            } else if (i == campos.size() - 1) {
                notas.requestFocus();
            } else {
                botonCerrar.requestFocus();
            }
        });
        d.setFocoInicial(campos.getFirst());
        dialogos.mostrar(d);
    }

    /** Un dedazo en los billetes grandes (80 por 8) pesa mucho más. No dice nada de cuánto se espera en la caja. */
    private static long limite(long denominacion) {
        return denominacion >= 10000 ? MUCHOS_BILLETES_GRANDES : MUCHAS_PIEZAS;
    }

    /** Lo que se vendió y lo que debe haber en el cajón: solo para la sede principal. */
    private static void llenarResumen(VBox resumen, ResumenTurno r) {
        resumen.getChildren().addAll(
                titulo("Efectivo"),
                fila("Con lo que empezó", r.turno().fondoInicialCentavos(), false),
                fila("Ventas en efectivo", r.ventasEfectivo(), false),
                fila("Entradas", r.entradas(), false),
                fila("Retiros", -r.retiros(), false));
        if (r.reembolsosEfectivo() > 0) {
            resumen.getChildren().add(fila("Devoluciones en efectivo", -r.reembolsosEfectivo(), false));
        }
        resumen.getChildren().addAll(
                new Separator(),
                fila("Efectivo esperado", r.efectivoEsperado(), true),
                new Spacer(8),
                titulo("Ventas del turno"),
                fila("Con tarjeta", r.ventasTarjeta(), false),
                fila("Por transferencia", r.ventasTransferencia(), false),
                fila("Total vendido", r.totalVentas(), true),
                texto("Ventas realizadas", String.valueOf(r.numeroVentas())),
                texto("Ventas canceladas", r.numeroCanceladas() + "  (" + Dinero.formatear(r.totalCancelado()) + ")"));
        if (r.numeroDevoluciones() > 0) {
            resumen.getChildren().addAll(
                    texto("Devoluciones", r.numeroDevoluciones() + "  (" + Dinero.formatear(r.totalDevuelto()) + ")"),
                    fila("Vendido menos devoluciones", r.ventaNeta(), true));
        }
    }

    private static Label titulo(String texto) {
        Label l = new Label(texto);
        l.getStyleClass().add("corte-titulo");
        return l;
    }

    private static HBox fila(String nombre, long centavos, boolean destacada) {
        return texto(nombre, Dinero.formatear(centavos), destacada);
    }

    private static HBox texto(String nombre, String valor) {
        return texto(nombre, valor, false);
    }

    private static HBox texto(String nombre, String valor, boolean destacada) {
        Label a = new Label(nombre);
        Label b = new Label(valor);
        HBox fila = new HBox(a, new Spacer(), b);
        fila.getStyleClass().add(destacada ? "corte-fila-destacada" : "corte-fila");
        return fila;
    }
}
