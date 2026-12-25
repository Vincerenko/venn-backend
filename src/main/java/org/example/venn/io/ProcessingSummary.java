package org.example.venn.io;

public record ProcessingSummary(long accepted, long declined, long duplicates, long invalid) {
}
