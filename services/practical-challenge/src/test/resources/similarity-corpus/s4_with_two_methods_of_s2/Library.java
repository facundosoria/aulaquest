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

    public double averagePages(List<Book> xs, String author) {
        int acc = 0;
        int n = 0;
        for (Book x : xs) {
            if (x.author().equals(author)) {
                acc += x.pages();
                n++;
            }
        }
        if (n == 0) {
            return 0;
        }
        return (double) acc / n;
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
        return books.stream().filter(book -> book.author().equalsIgnoreCase(author)).collect(Collectors.toList());
    }
}
