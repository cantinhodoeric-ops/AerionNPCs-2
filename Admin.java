package pt.aerion;

import java.util.*;

/** Validação das equipas de batalha. */
public class Admin {
    static boolean equipa(Dados.Npc n, String texto) {
        List<String> nova = new ArrayList<>();
        for (String parte : texto.toLowerCase(Locale.ROOT).split(",")) {
            String[] x = parte.trim().split("\\s+");
            if (x.length != 2 || Precos.especie(x[0]) == null) return false;
            int nivel = numero(x[1]);
            if (nivel < 1 || nivel > 100) return false;
            nova.add(x[0] + " " + nivel);
        }
        if (nova.isEmpty() || nova.size() > 6) return false;
        n.equipa = nova;
        n.aleatorio = false;
        return true;
    }

    static boolean aleatoria(Dados.Npc n, String texto) {
        String[] x = texto.trim().split("\\s+");
        if (x.length != 3) return false;
        int q = numero(x[0]), min = numero(x[1]), max = numero(x[2]);
        if (q < 1 || q > 6 || min < 1 || max > 100 || min > max) return false;
        n.qtd = q; n.nivelMin = min; n.nivelMax = max; n.aleatorio = true;
        return true;
    }

    static int numero(String s) {
        try { return Integer.parseInt(s); } catch (NumberFormatException e) { return -999; }
    }
}
