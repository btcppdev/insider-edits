import dev.btcpp.insideredits.Manuscript;
public final class ManuscriptTest {
    public static void main(String[] args) throws Exception {
        check(Manuscript.digest("abc").equals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"));
        check(!Manuscript.digest("a\r\nb").equals(Manuscript.digest("a\nb")));
        var rows = Manuscript.rows("a".repeat(39) + "😀x\n\nlast\n");
        check(rows.size() == 5 && rows.get(0).text.endsWith("😀"));
        check(rows.get(1).text.equals("x") && rows.get(1).line == 1);
        check(rows.get(3).line == 3 && rows.get(4).line == 4);
        check(Manuscript.pages(Manuscript.rows("x\n".repeat(22))) == 2);
        check(Manuscript.rows("\tword\r\n").get(0).text.equals("    word"));
        check(Manuscript.anchor("😀 test\nsecond", 2, "second")==8);
        check(Manuscript.anchor("first\nsecond", 1, "first\nsec")==0);
        try { Manuscript.anchor("same same",1,"same"); throw new AssertionError("ambiguous quote accepted"); } catch (Exception expected) {}
        try { Manuscript.anchor("first",1,"invented"); throw new AssertionError("invented quote accepted"); } catch (Exception expected) {}
        String source = "🙂 same same.\r\n" + "a".repeat(38) + "\tBOLT12\nlast";
        rows = Manuscript.rows(source);
        var tap = Manuscript.select(source, rows.get(0), 8, rows.get(0), 8, true);
        check(tap.line == 1 && tap.quote.equals("same") && tap.start == source.lastIndexOf("same"));
        check(Manuscript.anchor(source, tap.line, tap.quote, tap.start) == tap.start);
        try { Manuscript.anchor(source, 2, "same", tap.start); throw new AssertionError("wrong line accepted"); } catch (Exception expected) {}
        try { Manuscript.anchor(source, 1, "same", tap.start - 1); throw new AssertionError("wrong offset accepted"); } catch (Exception expected) {}
        check(Manuscript.select(source, rows.get(0), 0, rows.get(0), 0, true).quote.equals("🙂"));
        check(Manuscript.select(source, rows.get(2), 3, rows.get(2), 3, true).quote.equals("BOLT12"));
        check(Manuscript.select(source, rows.get(1), 39, rows.get(2), 1, false).quote.equals("\t"));
        var backward = Manuscript.select(source, rows.get(2), 5, rows.get(1), 37, false);
        check(backward.line == 2 && backward.quote.equals("a\tBOLT"));
        var across = Manuscript.select(source, rows.get(0), 11, rows.get(1), 1, false);
        check(across.quote.equals(".\r\naa"));
        String wrap = " ".repeat(38) + "Bitcoin.";
        rows = Manuscript.rows(wrap);
        check(Manuscript.select(wrap, rows.get(1), 1, rows.get(1), 1, true).quote.equals("Bitcoin"));
        wordWrap();
        System.out.println("Manuscript tests passed (Unicode, taps, drags, word wrapping, tabs and exact source anchors).");
    }
    static void wordWrap() throws Exception {
        String first = "Bitcoin miners choose transactions";
        String source = first + "  carefully, even on busy days.\r\n\n  Next paragraph.";
        var rows = Manuscript.rows(source);
        check(rows.size() == 4);
        check(rows.get(0).text.equals(first) && rows.get(1).text.equals("carefully, even on busy days."));
        check(rows.get(1).line == 1 && rows.get(2).text.isEmpty() && rows.get(3).line == 3);
        check(rows.get(3).text.equals("  Next paragraph."));
        var tap = Manuscript.select(source, rows.get(1), 1, rows.get(1), 1, true);
        check(tap.quote.equals("carefully") && tap.start == source.indexOf("carefully"));
        var drag = Manuscript.select(source, rows.get(0), first.indexOf("transactions"), rows.get(1), 8, false);
        check(drag.quote.equals("transactions  carefully"));
        check(Manuscript.anchor(source, drag.line, drag.quote, drag.start) == drag.start);
        check(Manuscript.rowFor(rows, 1, tap.start) == 1 && Manuscript.rowFor(rows, 1, -1) == 0);
        check(Manuscript.rowFor(rows, 3, -1) == 3 && Manuscript.rowFor(rows, 4, -1) == -1);

        String exact = first + " based";
        check(exact.length() == 40);
        rows = Manuscript.rows(exact + " on fees.");
        check(rows.size() == 2 && rows.get(0).text.equals(exact) && rows.get(1).text.equals("on fees."));
        check(Manuscript.rows(exact + " ").size() == 1);
        String hash = "abcdef0123456789".repeat(4);
        rows = Manuscript.rows("Hash " + hash + " done");
        check(rows.size() == 3 && rows.get(0).text.equals("Hash") && rows.get(1).text.length() == 40);
        check((rows.get(1).text + rows.get(2).text).equals(hash + " done"));
        String unicode = "🙂 ".repeat(17) + "**Bitcoin**";
        rows = Manuscript.rows(unicode);
        check(rows.get(1).text.equals("**Bitcoin**"));
        check(Manuscript.select(unicode, rows.get(1), 3, rows.get(1), 3, true).start == unicode.indexOf("Bitcoin"));
    }
    static void check(boolean value) { if (!value) throw new AssertionError(); }
}
