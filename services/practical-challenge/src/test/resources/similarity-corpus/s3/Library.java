package app;

import java.util.*;

public class Library {

    public List<String> availableTitles(List<Book> books) {
        List<String> list = new ArrayList<>();
        for (int i = 0; i < books.size(); i++) {
            Book b = books.get(i);
            if (b.available() == true) {
                list.add(b.title());
            }
        }
        list.sort(null);
        return list;
    }

    public double averagePages(List<Book> books, String author) {
        double total = 0;
        int n = 0;
        for (Book b : books) {
            if (author.equals(b.author())) {
                total = total + b.pages();
                n = n + 1;
            }
        }
        return n == 0 ? 0 : total / n;
    }

    public Map<String, Integer> countByAuthor(List<Book> books) {
        Map<String, Integer> map = new TreeMap<>();
        for (Book b : books) {
            map.merge(b.author(), 1, Integer::sum);
        }
        return map;
    }

    public List<Book> byAuthor(List<Book> books, String author) {
        List<Book> res = new ArrayList<>();
        for (Book b : books) {
            if (b.author().equalsIgnoreCase(author)) {
                res.add(b);
            }
        }
        return res;
    }
}
