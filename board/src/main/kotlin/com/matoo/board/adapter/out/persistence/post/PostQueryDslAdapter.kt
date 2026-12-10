package com.matoo.board.adapter.out.persistence.post

import com.matoo.board.adapter.out.persistence.comment.QCommentEntity
import com.matoo.board.application.model.PostSummary
import com.matoo.board.application.model.PostWithComments
import com.matoo.board.application.port.out.PostReadPort
import com.matoo.board.domain.model.Comment
import com.matoo.board.domain.model.Post
import com.matoo.core.constant.IdType
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.DateRangePredicates
import com.querydsl.core.types.Projections
import com.querydsl.jpa.impl.JPAQueryFactory
import org.springframework.aot.hint.MemberCategory
import org.springframework.aot.hint.annotation.RegisterReflection
import org.springframework.stereotype.Component

/**
 * Read-only QueryDSL adapter.
 * Soft-deleted rows are excluded with an explicit deleted_at IS NULL predicate instead of relying on
 * @SQLRestriction propagation (in particular, @SQLRestriction is not guaranteed on the unmapped ad-hoc comment join).
 * The read transaction boundary (consistency across the two queries) comes from BoardQueryService's readTx block.
 * Projections.constructor finds constructors by reflection, so the projection targets are registered for the native image.
 */
@RegisterReflection(
    classes = [PostSummary::class, Post::class, Comment::class],
    memberCategories = [MemberCategory.INVOKE_PUBLIC_CONSTRUCTORS],
)
@Component
class PostQueryDslAdapter(
    private val queryFactory: JPAQueryFactory,
) : PostReadPort {
    private val post = QPostEntity.postEntity
    private val comment = QCommentEntity.commentEntity

    /**
     * List: post LEFT JOIN comment then GROUP BY counts comments in one query (no N+1).
     * Pagination (limit/offset) is required: it keeps a public endpoint from loading the whole table.
     * Deleted comments are excluded by deleted_at IS NULL in the ON clause (the LEFT JOIN stays, so posts without comments count 0).
     */
    override fun findSummaries(
        limit: Int,
        offset: Long,
        createdAt: DateRange?,
    ): List<PostSummary> =
        queryFactory
            .select(
                Projections.constructor(
                    PostSummary::class.java,
                    post.postId,
                    post.title,
                    post.createdAt,
                    comment.commentId.count(),
                ),
            ).from(post)
            .leftJoin(comment)
            .on(
                comment.postId.eq(post.postId).and(comment.deletedAt.isNull),
            ).where(post.deletedAt.isNull, DateRangePredicates.within(post.createdAt, createdAt))
            .groupBy(post.postId, post.title, post.createdAt)
            .orderBy(post.createdAt.desc(), post.postId.desc())
            .offset(offset)
            .limit(limit.toLong())
            .fetch()

    /**
     * Detail: the result includes a collection (comments), so to avoid a cartesian product
     * it runs two projection queries, one post projection and a list of comment projections, then assembles them.
     */
    override fun findDetail(postId: IdType): PostWithComments? {
        val detail =
            queryFactory
                .select(
                    Projections.constructor(
                        Post::class.java,
                        post.postId,
                        post.userId,
                        post.title,
                        post.content,
                        post.createdAt,
                        post.updatedAt,
                    ),
                ).from(post)
                .where(post.postId.eq(postId), post.deletedAt.isNull)
                .fetchOne()
                ?: return null

        val comments =
            queryFactory
                .select(
                    Projections.constructor(
                        Comment::class.java,
                        comment.commentId,
                        comment.postId,
                        comment.userId,
                        comment.content,
                        comment.createdAt,
                        comment.updatedAt,
                    ),
                ).from(comment)
                .where(comment.postId.eq(postId), comment.deletedAt.isNull)
                .orderBy(comment.createdAt.asc(), comment.commentId.asc())
                .fetch()

        return PostWithComments(detail, comments)
    }
}
