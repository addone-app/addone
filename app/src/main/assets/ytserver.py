# aDDone: yt-dlp, который не выгружается между роликами.
# Python и yt-dlp загружаются один раз — следующий ролик открывается на 2–3 с быстрее, чем новым процессом на каждый
# запрос (так делает youtubedl-android). Запрос — строка JSON в stdin: {"id", "args": [...как в командной строке], "url"};
# ответ — строка JSON в stdout: {"id", "ok": <то же, что yt-dlp -J>} или {"id", "err": "..."}. Каждый запрос — свой поток.
import sys, json, threading

sys.path.insert(0, sys.argv[1])
import yt_dlp
from yt_dlp import YoutubeDL, parse_options

out_lock = threading.Lock()


def send(o):
    s = json.dumps(o, ensure_ascii=False, default=str)
    with out_lock:
        sys.stdout.write(s + "\n")
        sys.stdout.flush()


class Log:
    # ошибки — в ответ; ещё «Marking … watched» и предупреждения — чтобы проверить запись в историю (--mark-watched)
    def __init__(self):
        self.errors = []
        self.notes = []

    def debug(self, msg):
        m = str(msg)
        if "Marking" in m or "watched" in m:
            self.notes.append(m)

    def info(self, msg):
        self.debug(msg)

    def warning(self, msg):
        self.notes.append("WARNING: " + str(msg))

    def error(self, msg):
        self.errors.append(str(msg))


def slim(info):
    # ответ — одна строка JSON; у длинных роликов yt-dlp отдаёт десятки МБ (куски потока у каждого формата, автоперевод
    # субтитров на все языки), и строку в 33 МБ телефон не вмещает (OutOfMemory, 2026-12-07). Оставляем то, что читает
    # приложение: куски — только у раскадровки, автосубтитры — исходные (-orig) и русские
    if not isinstance(info, dict):
        return info
    # fragments — и в корне: без ffmpeg (на телефоне его нет) yt-dlp выбирает один формат и кладёт его поля прямо сюда
    for k in ("requested_downloads", "requested_formats", "requested_subtitles", "thumbnails", "_format_sort_fields", "fragments"):
        info.pop(k, None)
    ac = info.get("automatic_captions")
    if isinstance(ac, dict):
        info["automatic_captions"] = {k: v for k, v in ac.items() if k.endswith("-orig") or k in ("ru", "en")}
    for f in info.get("formats") or []:
        if isinstance(f, dict):
            if f.get("format_note") != "storyboard":
                f.pop("fragments", None)
            f.pop("downloader_options", None)
    for e in info.get("entries") or []:
        slim(e)
    return info


def run(req):
    rid = req.get("id")
    log = Log()
    try:
        po = parse_options(list(req.get("args", [])) + ["--", req["url"]])
        opts = dict(po.ydl_opts)
        opts.update({"logger": log, "quiet": True, "no_warnings": True, "noprogress": True,
                     "skip_download": True, "simulate": True})
        with YoutubeDL(opts) as ydl:
            # cookies.txt — одноразовый: приложение его уже удалило, а yt-dlp на выходе записал бы заново открытым текстом
            ydl.save_cookies = lambda: None
            info = ydl.extract_info(req["url"], download=False)
            # slim — и до sanitize_info: у закончившегося эфира куски — ленивый список на десятки тысяч ссылок, и
            # sanitize_info разворачивал его больше минуты («YouTube долго не отвечает», 2026-12-22)
            info = slim(ydl.sanitize_info(slim(info)))
        if isinstance(info, dict) and log.notes:
            info["_hubme_log"] = log.notes[-20:]
        send({"id": rid, "ok": info})
    except SystemExit as e:
        send({"id": rid, "err": "; ".join(log.errors) or ("exit %s" % e.code)})
    except BaseException as e:
        send({"id": rid, "err": "; ".join(log.errors) or str(e)})


send({"ready": yt_dlp.version.__version__})
for line in sys.stdin:
    line = line.strip()
    if not line:
        continue
    try:
        req = json.loads(line)
    except Exception:
        continue
    threading.Thread(target=run, args=(req,), daemon=True).start()
