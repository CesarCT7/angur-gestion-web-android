#!/usr/bin/env python3
"""Configura el correo del servicio angur-gestion en su VM."""
import argparse
import getpass
import os
from pathlib import Path
import re
import smtplib
import ssl
import subprocess
import sys
import tempfile
import time
from urllib.request import urlopen
import warnings

ENV = Path("/etc/angur-gestion/app.env")
PAGE = "http://127.0.0.1:18081/angur/recuperar-acceso"


def env_string(value):
    if any(ord(c) < 32 or ord(c) == 127 for c in value):
        raise ValueError("Los datos de correo no deben contener saltos de línea ni caracteres de control.")
    return '"' + value.replace("\\", "\\\\").replace('"', '\\"') + '"'


def replace_env(text):
    fd, filename = tempfile.mkstemp(prefix=".correo-", dir=ENV.parent)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as temp:
            temp.write(text)
        os.replace(filename, ENV)
    finally:
        Path(filename).unlink(missing_ok=True)


def restart_service():
    subprocess.run(["systemctl", "restart", "angur-gestion"], check=True)


def wait_for_form():
    deadline = time.monotonic() + 35
    while time.monotonic() < deadline:
        try:
            with urlopen(PAGE, timeout=3) as response:
                html = response.read().decode("utf-8")
            if 'action="/angur/recuperar-acceso"' in html and "Enviar enlace" in html:
                return
        except OSError:
            pass
        time.sleep(1)
    raise ValueError("La página de recuperación no habilitó el formulario.")


def main():
    parser = argparse.ArgumentParser(description="Activa el correo de Angur con credenciales SMTP.")
    parser.add_argument("proveedor", nargs="?", choices=["brevo"], help="usa el servidor y el puerto de Brevo")
    service = parser.parse_args().proveedor
    if os.geteuid() != 0 or not sys.stdin.isatty():
        sys.exit("Ejecuta esta utilidad con sudo desde una terminal interactiva de la VM.")
    baseline = ENV.read_text(encoding="utf-8")
    if service == "brevo":
        host, port = "smtp-relay.brevo.com", 587
        print("Brevo SMTP (STARTTLS). Necesitas un remitente verificado y una clave SMTP.")
    else:
        host = input("Servidor SMTP: ").strip()
        if not re.fullmatch(r"[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?", host) or "." not in host:
            raise ValueError("Escribe el nombre del servidor SMTP.")
        port = int(input("Puerto SMTP [587]: ").strip() or "587")
        if port not in (465, 587, 2525):
            raise ValueError("Usa un puerto SMTP autenticado: 465, 587 o 2525.")
    sender = input("Dirección remitente autorizada por el proveedor: ").strip()
    if not re.fullmatch(r"[^@\s]+@[^@\s]+\.[^@\s]+", sender):
        raise ValueError("Escribe la dirección de correo autorizada como remitente.")
    user = input("Login SMTP de Brevo: " if service == "brevo" else "Usuario SMTP: ").strip()
    prompt = "Clave SMTP de Brevo: " if service == "brevo" else "Contraseña de aplicación o clave SMTP: "
    with warnings.catch_warnings():
        warnings.simplefilter("error", getpass.GetPassWarning)
        try:
            password = getpass.getpass(prompt)
        except getpass.GetPassWarning:
            raise ValueError("Abre una terminal SSH interactiva para introducir la clave de forma privada.") from None
    if not user or not password:
        raise ValueError("El usuario SMTP y la clave son obligatorios.")
    implicit_tls = port == 465
    variables = {
        "AUTH_MAIL_ENABLED": "true",
        "AUTH_MAIL_FROM": sender,
        "SMTP_HOST": host,
        "SMTP_PORT": str(port),
        "SMTP_USER": user,
        "SMTP_PASSWORD": password,
        "SMTP_AUTH": "true",
        "SMTP_STARTTLS": str(not implicit_tls).lower(),
        "SMTP_SSL": str(implicit_tls).lower(),
    }
    retained = [line for line in baseline.splitlines()
                if line.split("=", 1)[0].strip() not in variables]
    next_env = "\n".join(retained + [f"{key}={env_string(value)}" for key, value in variables.items()]) + "\n"

    context = ssl.create_default_context()
    try:
        if implicit_tls:
            with smtplib.SMTP_SSL(host, port, timeout=10, context=context) as relay:
                relay.login(user, password)
        else:
            with smtplib.SMTP(host, port, timeout=10) as relay:
                relay.ehlo()
                relay.starttls(context=context)
                relay.ehlo()
                relay.login(user, password)
    except smtplib.SMTPAuthenticationError:
        raise ValueError("El proveedor rechazó el usuario o la clave SMTP.") from None
    except (OSError, smtplib.SMTPException):
        raise ValueError("No se pudo establecer una conexión SMTP cifrada.") from None

    replace_env(next_env)
    try:
        restart_service()
        wait_for_form()
    except (subprocess.CalledProcessError, ValueError):
        replace_env(baseline)
        restart_service()
        raise ValueError("El formulario no quedó activo. Se restauró la configuración anterior.") from None

    print("Correo activado. La conexión SMTP aceptó las credenciales y el formulario está listo.")
    print("No se envió un correo durante esta comprobación.")


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError) as error:
        sys.exit(str(error))
