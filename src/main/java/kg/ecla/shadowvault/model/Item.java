package kg.ecla.shadowvault.model;

import java.time.LocalDate;
import java.util.UUID;

// Only searchable metadata goes into the table.
public record Item(UUID id, EntryType type, String title, String website, Category category,
                   LocalDate created, LocalDate updated) {}
