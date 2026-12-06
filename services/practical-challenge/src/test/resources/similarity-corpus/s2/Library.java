package app;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class Library {
    public List<String> availableTitles(List<Book> books) {
        List<String> titles = new ArrayList<>();
        for (Book book : books) {
            if (book.available()) {
                titles.add(book.title());
            }
        }
        Collections.sort(titles);
        return titles;
    }

    public double averagePages(List<Book> books, String author) {
        int sum = 0;
        int count = 0;
        for (Book book : books) {
            if (book.author().equals(author)) {
                sum += book.pages();
                count++;
            }
        }
        if (count == 0) {
            return 0;
        }
        return (double) sum / count;
    }

    public Map<String, Integer> countByAuthor(List<Book> books) {
        Map<String, Integer> counts = new HashMap<>();
        for (Book book : books) {
            if (counts.containsKey(book.author())) {
                counts.put(book.author(), counts.get(book.author()) + 1);
            } else {
                counts.put(book.author(), 1);
            }
        }
        return counts;
    }

    public List<Book> byAuthor(List<Book> books, String author) {
        List<Book> out = new ArrayList<>();
        for (Book book : books) {
            if (book.author().equalsIgnoreCase(author)) {
                out.add(book);
            }
        }
        return out;
    }
}
