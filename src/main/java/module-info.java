module kg.ecla.shadowvault {
    requires javafx.controls;
    requires javafx.fxml;
    requires java.sql;
    requires java.net.http;
    requires jdk.httpserver;
    requires com.google.gson;
    requires java.desktop;
    requires org.xerial.sqlitejdbc;

    exports kg.ecla.shadowvault to javafx.graphics;
    opens kg.ecla.shadowvault.controller to javafx.fxml;
    opens kg.ecla.shadowvault.model to javafx.base;
}
