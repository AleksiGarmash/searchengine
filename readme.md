# Search Engine

Локальный поисковый движок по сайтам на Spring Boot.  
Обходит страницы, строит индекс лемм, отвечает на поисковые запросы с релевантностью.

## Стек технологий

| Слой | Технологии |
|------|-----------|
| Backend | Java 17, Spring Boot 3.1.5 |
| База данных | PostgreSQL 15+, Spring Data JPA |
| Краулер | Jsoup 1.16, ForkJoinPool |
| Лемматизатор | Apache Lucene Morphology 1.5 (russianmorphology) |
| Прочее | Lombok, Thymeleaf |

## Архитектура

```
src/main/java/searchengine/
├── config/          — конфигурация списка сайтов (SitesList, Site)
├── controllers/     — REST API (ApiController, DefaultController)
├── crawler/         — обход страниц (PageCrawler — ForkJoinPool RecursiveAction)
├── dto/             — объекты запросов и ответов
│   ├── indexing/    — ApiResponse
│   ├── search/      — SearchResponse, SearchResultItem
│   └── statistics/  — StatisticsResponse, DetailedStatisticsItem
├── lemmatizer/      — лемматизатор (LemmaAnalyzer)
├── model/           — JPA-сущности (Site, Page, Lemma, Index)
├── repository/      — Spring Data репозитории
└── services/        — бизнес-логика
    └── impl/        — IndexingServiceImpl, SearchServiceImpl, StatisticsServiceImpl
```

## Как запустить

### 1. Требования

- Java 17+
- Maven 3.8+
- PostgreSQL 15+
- Собранные JAR-библиотеки `russianmorphology` в локальном Maven-репозитории

### 2. Подготовка библиотеки лемматизатора

Библиотека Lucene Morphology не опубликована в Maven Central.  
Нужно собрать её из исходников один раз:

```bash
git clone https://github.com/AKuznetsov/russianmorphology.git
cd russianmorphology
mvn clean install -DskipTests
```

После этого JAR-файлы будут в `~/.m2/repository/org/apache/lucene/morphology/`.

### 3. Создать базу данных

```sql
CREATE DATABASE search_engine;
```

### 4. Настроить `application.yaml`

```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/search_engine
    username: postgres
    password: ваш_пароль

indexing-settings:
  sites:
    - url: https://www.playback.ru
      name: PlayBack.Ru
    - url: https://volochek.life
      name: Волочёк Life
  user-agent: Mozilla/5.0 (Windows NT 10.0; Win64; x64)
  referrer: https://www.google.com

server:
  port: 8081
```

> Добавьте только сайты из списка ниже — они проверены и доступны.

**Рекомендованные сайты для индексации:**
- http://www.playback.ru
- https://volochek.life
- http://radiomv.ru
- https://ipfran.ru
- https://www.lutherancathedral.ru
- https://dombulgakova.ru

### 5. Запустить

```bash
mvn spring-boot:run
```

Открыть: [http://localhost:8081](http://localhost:8081)

---

## API

| Метод | Эндпоинт | Описание |
|-------|----------|----------|
| GET | `/api/statistics` | Статистика по всем сайтам |
| GET | `/api/startIndexing` | Запустить полную индексацию |
| GET | `/api/stopIndexing` | Остановить индексацию |
| POST | `/api/indexPage?url=...` | Добавить / обновить отдельную страницу |
| GET | `/api/search?query=...&site=...&offset=0&limit=20` | Поиск |

### Примеры запросов через curl

```bash
# Статистика
curl http://localhost:8081/api/statistics

# Запустить индексацию
curl http://localhost:8081/api/startIndexing

# Остановить индексацию
curl http://localhost:8081/api/stopIndexing

# Индексировать одну страницу
curl -X POST "http://localhost:8081/api/indexPage?url=https://www.playback.ru/contacts"

# Поиск по всем сайтам
curl "http://localhost:8081/api/search?query=музыка&offset=0&limit=10"

# Поиск по конкретному сайту
curl "http://localhost:8081/api/search?query=доставка&site=https://www.playback.ru"
```

---

## Алгоритм поиска

1. Запрос разбивается на леммы (лемматизатор Lucene Morphology)
2. Исключаются союзы, предлоги, частицы и межд.
3. Исключаются леммы, встречающиеся на >85% страниц (слишком частые)
4. Леммы сортируются по возрастанию частоты (самые редкие — первыми)
5. По самой редкой лемме находятся страницы, затем пересечение с остальными
6. Для каждой страницы: абсолютная релевантность = сумма rank всех найденных лемм
7. Относительная релевантность = абсолютная / максимальная среди всех страниц
8. Страницы сортируются по убыванию релевантности
9. Из найденного окна текста формируется сниппет с `<b>выделением</b>` совпадений

---

## Структура БД

```
site        — сайты: url, name, status (INDEXING/INDEXED/FAILED), statusTime, lastError
page        — страницы: path, code, content, site_id | индекс на поле path
lemma       — леммы: lemma, frequency, site_id
index       — индекс: page_id, lemma_id, rank (количество вхождений леммы на странице)
```

---

## Запуск тестов

```bash
mvn test
```

Тесты не требуют запущенной БД или сети:
- `LemmaAnalyzerTest` — лемматизация, очистка HTML, фильтрация частей речи (требует JAR)
- `SearchServiceImplTest` — поиск, релевантность, пагинация (Mockito, без БД)
- `PageCrawlerTest` — фильтрация ссылок, stopFlag, дедупликация (Mockito, без сети)