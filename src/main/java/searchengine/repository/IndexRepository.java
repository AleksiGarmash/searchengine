package searchengine.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import searchengine.model.Index;
import searchengine.model.Lemma;
import searchengine.model.Page;
import searchengine.model.Site;

import java.util.List;

@Repository
public interface IndexRepository extends JpaRepository<Index, Integer> {
    List<Index> findByLemma(Lemma lemma);
    List<Index> findByPage(Page page);

    @Query("SELECT i FROM Index i WHERE i.page IN :pages AND  i.lemma IN :lemmas")
    List<Index> findByPageInAndLemmaIn(List<Page> pages, List<Lemma> lemmas);

    @Modifying
    @Transactional
    @Query("DELETE FROM Index i WHERE i.page IN (SELECT p FROM Page p WHERE p.site = :site)")
    void deleteBySite(Site site);

    @Modifying
    @Transactional
    @Query("DELETE FROM Index i WHERE i.page = :page")
    void deleteByPage(Page page);
}
