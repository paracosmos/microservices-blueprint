package com.matoo.board.adapter.out.persistence.post

import com.matoo.board.adapter.out.persistence.author.QMemberProfileEntity
import com.matoo.board.adapter.out.persistence.comment.QCommentEntity
import com.matoo.board.adapter.out.persistence.like.QPostLikeEntity
import com.matoo.board.application.model.CommentSort
import com.matoo.board.application.model.CommentView
import com.matoo.board.application.model.PostSort
import com.matoo.board.application.model.PostView
import com.matoo.board.application.port.out.PostReadPort
import com.matoo.core.constant.IdType
import com.matoo.core.support.query.DateRange
import com.matoo.core.support.query.DateRangePredicates
import com.matoo.core.support.query.PageQuery
import com.matoo.core.support.query.Sort
import com.matoo.core.support.query.SortDirection
import com.matoo.user.contracts.MemberStatus
import com.querydsl.core.types.Projections
import com.querydsl.core.types.dsl.ComparableExpressionBase
import com.querydsl.core.types.dsl.StringPath
import com.querydsl.jpa.impl.JPAQuery
import com.querydsl.jpa.impl.JPAQueryFactory
import org.springframework.aot.hint.MemberCategory
import org.springframework.aot.hint.annotation.RegisterReflection
import org.springframework.stereotype.Component

/**
 * Query side: reads live posts and comments as views, joining each author's nickname and photo from the author
 * copy (`member_profiles`, active members only). Dates are UTC days; projection targets are registered for
 * the native image.
 */
@RegisterReflection(
    classes = [PostView::class, CommentView::class],
    memberCategories = [MemberCategory.INVOKE_PUBLIC_CONSTRUCTORS],
)
@Component
class PostQueryDslAdapter(
    private val queryFactory: JPAQueryFactory,
) : PostReadPort {
    private val post = QPostEntity.postEntity
    private val comment = QCommentEntity.commentEntity
    private val author = QMemberProfileEntity.memberProfileEntity
    private val like = QPostLikeEntity.postLikeEntity

    private val postView =
        Projections.constructor(
            PostView::class.java,
            post.postId,
            post.userId,
            author.nickname,
            author.avatarUrl,
            post.title,
            post.content,
            post.createdAt,
            post.likeCount,
        )

    private val commentView =
        Projections.constructor(
            CommentView::class.java,
            comment.commentId,
            comment.postId,
            comment.userId,
            author.nickname,
            author.avatarUrl,
            comment.content,
            comment.createdAt,
        )

    private val isLive = post.deletedAt.isNull.and(post.hiddenAt.isNull)

    private fun posts(): JPAQuery<PostView> =
        queryFactory
            .select(postView)
            .from(post)
            .leftJoin(author)
            .on(authorOf(post.userId))
            .where(isLive)

    private fun comments(): JPAQuery<CommentView> =
        queryFactory
            .select(commentView)
            .from(comment)
            .leftJoin(author)
            .on(authorOf(comment.userId))
            .where(comment.deletedAt.isNull)

    private fun authorOf(userId: StringPath) = author.userId.eq(userId).and(author.status.eq(MemberStatus.ACTIVE.value))

    // The id breaks ties in the same direction, so pages never overlap.
    private fun <T> JPAQuery<T>.sorted(
        direction: SortDirection,
        column: ComparableExpressionBase<*>,
        id: StringPath,
    ): JPAQuery<T> =
        when (direction) {
            SortDirection.ASC -> orderBy(column.asc(), id.asc())
            SortDirection.DESC -> orderBy(column.desc(), id.desc())
        }

    override fun findPost(postId: IdType): PostView? = posts().where(post.postId.eq(postId)).fetchOne()

    override fun postExists(postId: IdType): Boolean =
        queryFactory
            .selectOne()
            .from(post)
            .where(post.postId.eq(postId), isLive)
            .fetchFirst() != null

    override fun findPosts(
        page: PageQuery,
        createdAt: DateRange,
        sort: Sort<PostSort>,
    ): List<PostView> =
        posts()
            .where(DateRangePredicates.within(post.createdAt, createdAt))
            .sorted(
                sort.direction,
                when (sort.field) {
                    PostSort.CREATED_AT -> post.createdAt
                },
                post.postId,
            ).offset(page.offset)
            .limit(page.limit.toLong())
            .fetch()

    override fun countPosts(createdAt: DateRange): Long =
        queryFactory
            .select(post.postId.count())
            .from(post)
            .where(isLive, DateRangePredicates.within(post.createdAt, createdAt))
            .fetchOne() ?: 0L

    // One statement: the inner join hides a comment whose post was deleted or hidden.
    override fun findComment(commentId: IdType): CommentView? =
        comments()
            .innerJoin(post)
            .on(post.postId.eq(comment.postId), isLive)
            .where(comment.commentId.eq(commentId))
            .fetchOne()

    override fun findComments(
        postId: IdType,
        page: PageQuery,
        sort: Sort<CommentSort>,
    ): List<CommentView> =
        comments()
            .where(comment.postId.eq(postId))
            .sorted(
                sort.direction,
                when (sort.field) {
                    CommentSort.CREATED_AT -> comment.createdAt
                },
                comment.commentId,
            ).offset(page.offset)
            .limit(page.limit.toLong())
            .fetch()

    override fun countComments(postId: IdType): Long =
        queryFactory
            .select(comment.commentId.count())
            .from(comment)
            .where(comment.postId.eq(postId), comment.deletedAt.isNull)
            .fetchOne() ?: 0L

    override fun findPostsByIds(ids: Collection<IdType>): List<PostView> =
        if (ids.isEmpty()) emptyList() else posts().where(post.postId.`in`(ids)).fetch()

    override fun findLikedPostIds(
        userId: IdType,
        postIds: Collection<IdType>,
    ): List<IdType> =
        if (postIds.isEmpty()) {
            emptyList()
        } else {
            queryFactory
                .select(like.postId)
                .from(like)
                .innerJoin(post)
                .on(post.postId.eq(like.postId), isLive)
                .where(like.userId.eq(userId), like.postId.`in`(postIds))
                .fetch()
        }

    override fun findPostsAfter(
        after: IdType?,
        limit: Int,
    ): List<PostView> =
        posts()
            .where(after?.let { post.postId.gt(it) })
            .orderBy(post.postId.asc())
            .limit(limit.toLong())
            .fetch()
}
