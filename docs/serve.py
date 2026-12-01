"""Tiny download server for the Gig Budget APK.

Serves this folder on 0.0.0.0:3000 with the Android package content type and
an attachment disposition, so a browser downloads the file instead of trying
to open it.
"""
import http.server
import os
import socketserver

ROOT = os.path.dirname(os.path.abspath(__file__))


class Handler(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *args, **kwargs):
        super().__init__(*args, directory=ROOT, **kwargs)

    def guess_type(self, path):
        # Sent once, by send_head, so the header is not duplicated.
        if str(path).endswith(".apk"):
            return "application/vnd.android.package-archive"
        return super().guess_type(path)

    def end_headers(self):
        requested = self.path.split("?")[0]
        if requested.endswith(".apk"):
            # Name the file after what was asked for, so a new build is never saved under the last
            # build's name (browsers then refuse it as a duplicate or install the wrong name).
            name = os.path.basename(requested).replace('"', "")
            self.send_header("Content-Disposition", 'attachment; filename="%s"' % name)
            self.send_header("Cache-Control", "no-store")
        super().end_headers()

    def log_message(self, fmt, *args):
        print("%s %s" % (self.address_string(), fmt % args), flush=True)


socketserver.ThreadingTCPServer.allow_reuse_address = True
with socketserver.ThreadingTCPServer(("0.0.0.0", 3000), Handler) as httpd:
    print("serving %s on 0.0.0.0:3000" % ROOT, flush=True)
    httpd.serve_forever()
