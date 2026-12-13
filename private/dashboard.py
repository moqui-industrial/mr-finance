"""Terminal dashboard. The alternate screen keeps rows out of normal scrollback."""

import curses
import time
import unicodedata


def display(value):
    return "".join(
        c if c.isprintable() and unicodedata.category(c)[0] != "C" else " "
        for c in value
    )


def pages(view):
    overview = []
    for page in ("Cash flow", "Accounts", "Transactions", "Budget"):
        overview.extend(view[page][:4])
    return {
        "Dashboard": overview,
        **{p: view[p] for p in ("Accounts", "Transactions", "Cash flow", "Budget")},
    }


def dashboard(view):
    sections = pages(view)
    tabs = list(sections)

    def run(screen):
        curses.curs_set(0)
        screen.timeout(60000)
        screen.keypad(True)
        accent = curses.A_BOLD
        if curses.has_colors():
            curses.use_default_colors()
            curses.init_pair(1, curses.COLOR_CYAN, -1)
            accent |= curses.color_pair(1)
        index = offset = 0
        while True:
            height, width = screen.getmaxyx()
            if width < 44 or height < 12:
                raise SystemExit("Use a terminal of at least 44 columns and 12 rows.")
            screen.erase()

            def put(y, x, value, style=0, width=width):
                screen.addnstr(y, x, display(value), width - x - 1, style)

            put(1, 2, f"Mr. Finance   /   {tabs[index]}    {view['month']}", accent)
            put(2, 2, "Bank check   " + (view["checked"] or "Never"))
            put(
                4,
                2,
                "   ".join(f"{i + 1} {tab}" for i, tab in enumerate(tabs)),
                curses.A_BOLD,
            )
            rows = sections[tabs[index]]
            count = (height - 8) // 2
            offset = max(0, min(offset, len(rows) - count))
            if not rows:
                put(6, 2, "No entries for this month.")
            for i, row in enumerate(rows[offset : offset + count]):
                value = row["value"]
                y = 6 + 2 * i
                if len(value) > width - 8:
                    value = "See report for full amount"
                x = width - 3 - len(value)
                put(y, 2, row["name"][: max(0, x - 4)], curses.A_BOLD)
                put(y, x, value, accent)
                put(y + 1, 2, row["detail"])
            put(height - 2, 2, "← → Pages   ↑ ↓ Scroll   Q Lock   ·   60s idle lock")
            screen.refresh()
            start = time.monotonic()
            key = screen.getch()
            if key in (ord("q"), ord("Q"), 27, -1) or time.monotonic() - start >= 60:
                return
            if key in (curses.KEY_LEFT, curses.KEY_RIGHT):
                index = (index + (1 if key == curses.KEY_RIGHT else -1)) % len(tabs)
                offset = 0
            elif ord("1") <= key <= ord("5"):
                index, offset = key - ord("1"), 0
            elif key == curses.KEY_UP:
                offset -= 1
            elif key == curses.KEY_DOWN:
                offset += 1

    curses.wrapper(run)
