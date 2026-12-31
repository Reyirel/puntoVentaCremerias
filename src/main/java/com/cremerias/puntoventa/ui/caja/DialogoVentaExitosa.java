package com.cremerias.puntoventa.ui.caja;

import com.cremerias.puntoventa.model.Ticket;
import com.cremerias.puntoventa.ui.componentes.Dialogo;
import com.cremerias.puntoventa.ui.componentes.Dialogos;
import com.cremerias.puntoventa.util.Dinero;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/** Confirmación de la venta con el cambio en grande. */
final class DialogoVentaExitosa {

    private static final long VER_CAMBIO_MS = 700;

    private DialogoVentaExitosa() {
    }

    /** @param alEscribir la primera letra o número de lo siguiente: la ventana ya se cerró y lo demás cae en la búsqueda */
    static void mostrar(Dialogos dialogos, Ticket ticket, Runnable alImprimir, Runnable alTerminar,
                        java.util.function.Consumer<String> alEscribir) {
        Dialogo d = new Dialogo("¡Venta registrada!", "Folio " + ticket.folio(), "mdi2c-check-circle",
                Dialogo.Tono.EXITO).hecho();
        d.setPrefWidth(460);

        VBox caja = new VBox(4);
        caja.setAlignment(Pos.CENTER);
        caja.getStyleClass().add("exito-cambio");
        Label etiqueta = new Label(ticket.cambioCentavos() > 0 ? "CAMBIO" : "TOTAL COBRADO");
        etiqueta.getStyleClass().add("exito-cambio-etiqueta");
        Label monto = new Label(Dinero.formatear(ticket.cambioCentavos() > 0 ? ticket.cambioCentavos()
                : ticket.totalCentavos()));
        monto.getStyleClass().add("exito-cambio-monto");
        caja.getChildren().addAll(etiqueta, monto);

        VBox detalle = new VBox(4);
        detalle.getStyleClass().add("exito-detalle");
        detalle.getChildren().add(fila("Total de la venta", Dinero.formatear(ticket.totalCentavos())));
        for (Ticket.PagoTicket p : ticket.pagos()) {
            detalle.getChildren().add(fila(p.metodo().nombre(), Dinero.formatear(p.recibidoCentavos())));
        }
        Label seguir = new Label("Escanea o escribe el siguiente producto para seguir");
        seguir.getStyleClass().add("texto-ayuda");
        seguir.setMaxWidth(Double.MAX_VALUE);
        seguir.setAlignment(Pos.CENTER);
        d.setContenido(caja, detalle, seguir);

        Runnable terminar = () -> {
            d.cerrar();
            alTerminar.run();
        };
        long abierta = System.currentTimeMillis();
        // Lo que se escanea o se escribe con esta ventana abierta es del siguiente cliente: pasa a la búsqueda desde la
        // primera letra. Juntándolo aquí, el espacio de «leche entera» pulsaba «Nueva venta» y se vendía otra leche.
        d.addEventFilter(javafx.scene.input.KeyEvent.KEY_TYPED, e -> {
            String c = e.getCharacter();
            if (!c.isEmpty() && Character.isLetterOrDigit(c.charAt(0)) && !e.isShortcutDown() && !e.isAltDown()) {
                e.consume();
                d.cerrar();
                alEscribir.accept(c);
            }
        });
        Runnable siguiente = () -> {
            if (System.currentTimeMillis() - abierta > VER_CAMBIO_MS) {
                terminar.run();
            } // un Enter de más al cobrar: que alcance a leerse el cambio
        };
        Button[] nuevaVenta = new Button[1];
        d.agregarBoton("Imprimir ticket", "mdi2p-printer-outline", () -> {
            alImprimir.run();
            nuevaVenta[0].requestFocus(); // el cursor se quedaba aquí y el Enter de seguir sacaba otro ticket
        }, "");
        Button nueva = d.agregarBoton("Nueva venta", "mdi2c-cart-outline", siguiente, "accent", "large");
        nuevaVenta[0] = nueva;
        d.setAlCancelar(terminar);
        d.setAlConfirmar(siguiente);
        d.setFocoInicial(nueva);
        // Solo se dibuja la palomita: el cambio se lee en cuanto sale.
        dialogos.mostrar(d);
    }

    private static javafx.scene.layout.HBox fila(String izquierda, String derecha) {
        Label a = new Label(izquierda);
        Label b = new Label(derecha);
        b.getStyleClass().add("texto-negrita");
        javafx.scene.layout.HBox fila = new javafx.scene.layout.HBox(a, new atlantafx.base.controls.Spacer(), b);
        fila.setAlignment(Pos.CENTER_LEFT);
        return fila;
    }
}
