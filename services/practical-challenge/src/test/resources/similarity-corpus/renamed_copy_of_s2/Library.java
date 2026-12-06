package app;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class Library {
    public List<String> availableTitles(List<Book> items) {
        List<String> names = new ArrayList<>();
        for (Book it : items) {
            if (it.available()) {
                names.add(it.title());
            }
        }
        Collections.sort(names);
        return names;
    }

    public double averagePages(List<Book> items, String writer) {
        int acc = 0;
        int n = 0;
        for (Book it : items) {
            if (it.author().equals(writer)) {
                acc += it.pages();
                n++;
            }
        }
        if (n == 0) {
            return 0;
        }
        return (double) acc / n;
    }

    public Map<String, Integer> cantByAuthor(List<Book> items) {
        Map<String, Integer> tally = new HashMap<>();
        for (Book it : items) {
            if (tally.containsKey(it.author())) {
                tally.put(it.author(), tally.get(it.author()) + 1);
            } else {
                tally.put(it.author(), 1);
            }
        }
        return tally;
    }

    public List<Book> byAuthor(List<Book> items, String writer) {
        List<Book> found = new ArrayList<>();
        for (Book it : items) {
            if (it.author().equalsIgnoreCase(writer)) {
                found.add(it);
            }
        }
        return found;
    }
}
