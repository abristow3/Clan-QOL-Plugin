package com.clanqol.clanpanel;

import java.awt.image.BufferedImage;
import java.util.List;
import net.runelite.api.widgets.Widget;

// one row of the clan player list that has a note, flag or timezone to draw.
// built by ClanNoteOverlay when its cache is stale
final class ClanNoteRow
{
    final List<Widget> widgets;
    final String note;
    final String flagCode;
    final BufferedImage flagImage;
    final String timezoneId;

    ClanNoteRow(List<Widget> widgets, String note, String flagCode, BufferedImage flagImage, String timezoneId)
    {
        this.widgets = widgets;
        this.note = note;
        this.flagCode = flagCode;
        this.flagImage = flagImage;
        this.timezoneId = timezoneId;
    }
}