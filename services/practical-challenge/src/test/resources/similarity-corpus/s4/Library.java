package app;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class Library {
    public List<String> availableTitles(List<Book> books) {
        return books.stream()
                .filter(book -> book.available())
                .map(book -> book.title())
                .sorted()
                .toList();
    }

    public double averagePages(List<Book> books, String author) {
        return books.stream()
                .filter(book -> book.author().equals(author))
                .mapToDouble(book -> book.pages())
                .average()
                .orElse(0.0);
    }

    public Map<String, Integer> countByAuthor(List<Book> books) {
        return books.stream().collect(Collectors.groupingBy(Book::author, Collectors.summingInt(book -> 1)));
    }

    public List<Book> byAuthor(List<Book> books, String author) {
        return books.stream().filter(book -> book.author().equalsIgnoreCase(author)).collect(Collectors.toList());
    }
}
