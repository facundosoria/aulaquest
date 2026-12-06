package app;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class Library {
    public List<String> availableTitles(List<Book> books) {
        if (books == null) {
            throw new IllegalArgumentException("books is null");
        }
        return books.stream().filter(Book::available).map(Book::title).sorted().collect(Collectors.toList());
    }

    public double averagePages(List<Book> books, String author) {
        return books.stream().filter(b -> b.author().equals(author)).mapToInt(Book::pages).average().orElse(0);
    }

    public Map<String, Integer> countByAuthor(List<Book> bs) {
        Map<String, Integer> tally = new HashMap<>();
        for (Book b : bs) {
            if (tally.containsKey(b.author())) {
                tally.put(b.author(), tally.get(b.author()) + 1);
            } else {
                tally.put(b.author(), 1);
            }
        }
        return tally;
    }

    public List<Book> byAuthor(List<Book> books, String author) {
        return books.stream().filter(b -> b.author().equalsIgnoreCase(author)).collect(Collectors.toList());
    }

    public int totalPages(List<Book> books) {
        int total = 0;
        for (Book b : books) {
            total += b.pages();
        }
        return total;
    }
}
