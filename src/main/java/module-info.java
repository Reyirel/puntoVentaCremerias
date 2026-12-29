module com.cremerias.puntoventa {
    requires javafx.controls;
    requires javafx.fxml;
    requires java.sql;
    requires java.net.http;
    requires java.desktop;

    requires atlantafx.base;
    requires org.kordamp.ikonli.core;
    requires org.kordamp.ikonli.javafx;
    requires org.kordamp.ikonli.materialdesign2;
    requires org.kordamp.ikonli.feather;

    requires org.xerial.sqlitejdbc;
    requires bcrypt;
    requires org.slf4j;
    requires com.sun.jna;
    requires com.fasterxml.jackson.databind;
    requires com.google.zxing;

    opens com.cremerias.puntoventa.ui to javafx.fxml;
    opens com.cremerias.puntoventa.ui.caja to javafx.fxml;
    opens com.cremerias.puntoventa.ui.supervisor to javafx.fxml;
    opens com.cremerias.puntoventa.ui.admin to javafx.fxml;

    // La hoja de estilos crea el calendario por su nombre.
    exports com.cremerias.puntoventa.ui.componentes to javafx.controls;
    exports com.cremerias.puntoventa;
}
