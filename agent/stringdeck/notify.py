"""The PC's notifications on the phone. Off until it is switched on, and each app can be left out."""
import threading
import time


def _texts(n) -> list:
    out = []
    for b in n.notification.visual.bindings:
        out += [t.text.strip() for t in b.get_text_elements() if t.text and t.text.strip()]
        if out:
            break
    return out


class Notes(threading.Thread):
    """Reads Windows' notification centre. Nothing is kept: a notification that is gone on the PC is gone here."""

    def __init__(self, changed, fresh):
        super().__init__(daemon=True, name="notes")
        self._changed, self._fresh = changed, fresh
        self.wanted = threading.Event()
        self.items = []
        self.problem = None
        self._go = threading.Event()
        self._gone = []

    def dismiss(self, ids: list):
        self._gone += [int(i) for i in ids]
        self._go.set()

    def forget(self):
        self.items = []

    def run(self):
        first = True
        while True:
            if not self.wanted.is_set():
                first = True
                self.wanted.wait()
            self._go.clear()
            try:
                self._turn(first)
                first = False
            except Exception as e:
                text = "Windows doesn't let String Deck read notifications. Allow it in Settings, Privacy, Notifications."
                if self.problem != text:
                    self.problem = text
                    print(f"[notes] {e}")
                    self._changed([])
                time.sleep(20)
            self._go.wait(1.2)

    def _turn(self, first: bool):
        from winrt.windows.ui.notifications import NotificationKinds
        from winrt.windows.ui.notifications.management import UserNotificationListener, UserNotificationListenerAccessStatus as Access
        ear = UserNotificationListener.current
        if ear.get_access_status() != Access.ALLOWED:
            raise PermissionError("no access")
        while self._gone:
            try:
                ear.remove_notification(self._gone.pop())
            except OSError:
                pass
        items = []
        for n in ear.get_notifications_async(NotificationKinds.TOAST).get():
            try:
                texts = _texts(n)
                if not texts:
                    continue
                try:
                    app, aid = n.app_info.display_info.display_name, n.app_info.app_user_model_id
                except (OSError, AttributeError):
                    app, aid = "Windows", None
                items.append({"id": n.id, "app": app[:60], "icon": "app:" + aid if aid else None, "title": texts[0][:120],
                              "text": " ".join(texts[1:])[:400], "at": int(n.creation_time.timestamp())})
            except OSError:
                continue
        items.sort(key=lambda x: -x["at"])
        items = items[:50]
        if items != self.items or self.problem:
            old = {(x["id"], x["title"], x["text"]) for x in self.items}
            new = [] if first else [x for x in items if (x["id"], x["title"], x["text"]) not in old]
            self.items, self.problem = items, None
            self._changed(items)
            for x in reversed(new[:3]):
                self._fresh(x)
