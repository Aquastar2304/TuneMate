FROM python:3.11-slim

WORKDIR /app

RUN apt-get update && apt-get install -y --no-install-recommends gcc     && rm -rf /var/lib/apt/lists/*

COPY requirements.txt .
RUN pip install --no-cache-dir torch       --index-url https://download.pytorch.org/whl/cpu     && pip install --no-cache-dir -r requirements.txt

# Bake both models into the image. Without this they download on the first
# request after every cold start and the first user waits 30 seconds
# (section 12).
RUN python -m spacy download en_core_web_sm
RUN python -c "from sentence_transformers import SentenceTransformer;     SentenceTransformer('all-MiniLM-L6-v2')"

COPY . .

EXPOSE 8000
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000"]
