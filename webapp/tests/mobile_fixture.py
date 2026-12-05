"""Mobile session for exercising the built app with intercepted requests and a fictitious account."""
from pathlib import Path

WEB = Path(__file__).resolve().parents[2] / "web"
ORIGIN = "http://127.0.0.1:5187"
CORS = {"Access-Control-Allow-Origin": ORIGIN, "Access-Control-Allow-Methods": "GET, POST, PUT, OPTIONS",
        "Access-Control-Allow-Headers": "authorization, apikey, content-type, x-upsert"}

def doc(path, data):
    return {"path": path, "data": data, "version": 1}

def mobile_context(browser):
    context = browser.new_context(viewport={"width": 360, "height": 710}, device_scale_factor=2,
                                  is_mobile=True, has_touch=True, service_workers="block")
    context.add_init_script("""if (location.origin === 'http://127.0.0.1:5187') {
      const exp = Math.floor(Date.now()/1000) + 3600;
      const token = btoa('{"alg":"HS256","typ":"JWT"}') + '.' + btoa(JSON.stringify({sub:"tester",exp})) + '.mock';
      localStorage.setItem('univia-web-auth',JSON.stringify({access_token:token,refresh_token:"mock",expires_at:exp,expires_in:3600,
        token_type:"bearer",user:{id:"tester",app_metadata:{},user_metadata:{},aud:"authenticated"}}));
    }""")
    return context

def serve_asset(route, url):
    if route.request.method == "OPTIONS":
        route.fulfill(status=204, headers=CORS)
        return True
    if url.hostname != "127.0.0.1":
        return False
    rel = url.path.lstrip("/")
    path = (WEB / (rel + "index.html" if rel.endswith("/") else rel)).resolve()
    if path.is_relative_to(WEB) and rel.startswith(("app/", "assets/", "fonts/", "icons/")) and path.is_file():
        route.fulfill(path=path)
    else:
        route.fulfill(status=404, body="")
    return True
