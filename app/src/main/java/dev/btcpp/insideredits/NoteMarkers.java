package dev.btcpp.insideredits;

import org.json.JSONArray;
import org.json.JSONObject;

/** The margin and the notes column share one numbering and row mapping per layout. */
final class NoteMarkers {
    final JSONArray notes;
    private final int[] noteRows;
    private final JSONObject[] targets;
    private final String[] labels;

    NoteMarkers(Reading reading, JSONArray notes) {
        this.notes = notes;
        noteRows = new int[notes.length()];
        targets = new JSONObject[reading.rows.size()];
        labels = new String[targets.length];
        for (int i = 0; i < notes.length(); i++) {
            JSONObject note = notes.optJSONObject(i);
            int row = reading.noteRow(note);
            noteRows[i] = row;
            if (row < 0 || row >= targets.length) continue;
            // A shared marker names the last note. The sidebar shows the whole group.
            labels[row] = (i + 1) + (targets[row] == null ? "" : "+");
            targets[row] = note;
        }
    }

    int rowOf(int noteIndex) { return noteRows[noteIndex]; }
    String label(int row) { return labels[row]; }

    JSONObject at(int page, float x, float y) {
        // Allow a little slack on the outside, but never take a tap on the text.
        if (x < -8 || x >= Manuscript.LEFT) return null;
        int row = ProofMark.rowAt(y);
        if (row < 0 || row >= Manuscript.ROWS) return null;
        int index = page * Manuscript.ROWS + row;
        return index >= 0 && index < targets.length ? targets[index] : null;
    }
}
