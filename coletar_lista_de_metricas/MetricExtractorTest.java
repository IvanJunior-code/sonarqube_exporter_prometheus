import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

public class MetricExtractorTest {
    public static void main(String[] args) throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create("https://javadocs.sonarsource.org/9.9.0.229/org/sonar/api/measures/CoreMetrics.html"))
            .build();

        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        String html = response.body();

        Document doc = Jsoup.parse(html);
        Elements rows = doc.select("table tr");
        
        for (Element row : rows) {
            
            // Ignora a seção de métodos que vem depois da seção Fields na página
            if (row.text().contains("Modifier and Type") && row.text().contains("Method")) {
                break;
            }

            Element td = row.selectFirst("span.deprecatedLabel");

            // Ignora métricas deprecated
            if (td == null) {
                Element th = row.selectFirst("th.colSecond");
                if (th != null) {
                    Element link = th.selectFirst("a");
                    if (link != null) {
                        String metricName = link.text();
                        System.out.println(metricName);
                    }
                }
            }
            
        }
    }
}