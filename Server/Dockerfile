FROM python:3.13-slim
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt && useradd --uid 10001 --no-create-home dsh
RUN install -d -m 0700 -o dsh -g dsh /var/lib/dshan/startup-reports
COPY app.py startup_reports.py gunicorn.conf.py ./
USER dsh
EXPOSE 8787
CMD ["gunicorn", "--config", "gunicorn.conf.py", "app:app"]
